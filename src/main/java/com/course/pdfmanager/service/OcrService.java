package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.dao.OcrRecordMapper;
import com.course.pdfmanager.dto.OcrStatus;
import com.course.pdfmanager.entity.Document;
import com.course.pdfmanager.entity.OcrRecord;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * OCR 识别：后台异步执行，逐页渲染后调用 Tesseract，结果入 t_ocr_record。
 * 支持指定页码范围、进度轮询、取消任务和识别文本导出。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OcrService {

    private final DocumentMapper documentMapper;
    private final OcrRecordMapper ocrRecordMapper;
    private final FileStorageService fileStorageService;
    private final LogService logService;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Map<Integer, OcrStatus> statusMap = new ConcurrentHashMap<>();
    private final Map<Integer, Boolean> cancelFlags = new ConcurrentHashMap<>();

    @Value("${app.ocr.enabled:true}")
    private boolean enabled;

    @Value("${app.ocr.executable:}")
    private String executable;

    @Value("${app.ocr.lang:chi_sim+eng}")
    private String lang;

    @Value("${app.ocr.dpi:200}")
    private int dpi;

    public OcrStatus trigger(Integer docId, Integer userId, String ip) {
        return trigger(docId, userId, 0, 0, ip);
    }

    public OcrStatus trigger(Integer docId, Integer userId, Integer pageFrom, Integer pageTo, String ip) {
        Document doc = documentMapper.selectById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        int total = doc.getPageCount() == null ? 0 : doc.getPageCount();
        if (total <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "文档页数未知，无法执行 OCR");
        }
        int from = pageFrom == null || pageFrom < 1 ? 1 : pageFrom;
        int to = pageTo == null || pageTo < 1 ? total : pageTo;
        if (from > total || to > total || from > to) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "OCR 页码范围不合法，文档共 " + total + " 页");
        }

        OcrStatus status = statusMap.computeIfAbsent(docId, k -> new OcrStatus());
        synchronized (status) {
            if (OcrStatus.RUNNING.equals(status.getState())) {
                return status;
            }
            status.setDocId(docId);
            status.setState(OcrStatus.RUNNING);
            status.setMessage("识别任务已提交，正在后台执行");
            status.setStartTime(LocalDateTime.now());
            status.setEndTime(null);
            status.setPageFrom(from);
            status.setPageTo(to);
            status.setTotalPages(to - from + 1);
            status.setDonePages(0);
            status.setProgressPercent(0);
            status.setCurrentPage(0);
            status.setPageCount(0);
        }
        cancelFlags.remove(docId);
        executor.submit(() -> runTask(docId, userId, from, to, ip));
        logService.record(userId, "OCR", "触发OCR识别：docId=" + docId + "，页码 " + from + "-" + to, ip);
        return status;
    }

    public OcrStatus status(Integer docId) {
        OcrStatus status = statusMap.get(docId);
        if (status != null) {
            return status;
        }
        OcrStatus idle = new OcrStatus();
        idle.setDocId(docId);
        long count = ocrRecordMapper.selectCount(new QueryWrapper<OcrRecord>().eq("doc_id", docId));
        if (count > 0) {
            idle.setState(OcrStatus.SUCCESS);
            idle.setPageCount((int) count);
            idle.setProgressPercent(100);
            idle.setMessage("已存在识别文本，共 " + count + " 页");
        } else {
            idle.setMessage("尚未执行识别");
        }
        return idle;
    }

    public List<OcrStatus> tasks() {
        return statusMap.values().stream()
                .sorted(Comparator.comparing(OcrStatus::getStartTime,
                        Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    public void cancel(Integer docId) {
        cancelFlags.put(docId, Boolean.TRUE);
        OcrStatus status = statusMap.get(docId);
        if (status != null && OcrStatus.RUNNING.equals(status.getState())) {
            status.setMessage("正在取消，已完成的页会保留");
        }
    }

    public String exportText(Integer docId) {
        List<OcrRecord> records = ocrRecordMapper.selectList(new QueryWrapper<OcrRecord>()
                .eq("doc_id", docId).orderByAsc("page_no"));
        if (records.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "该文档尚无 OCR 文本");
        }
        StringBuilder builder = new StringBuilder();
        for (OcrRecord record : records) {
            builder.append("===== 第 ").append(record.getPageNo()).append(" 页 =====\n")
                    .append(record.getText() == null ? "" : record.getText()).append("\n\n");
        }
        return builder.toString();
    }

    public boolean hasText(Integer docId) {
        Long count = ocrRecordMapper.selectCount(new QueryWrapper<OcrRecord>().eq("doc_id", docId));
        return count != null && count > 0;
    }

    private void runTask(Integer docId, Integer userId, int from, int to, String ip) {
        OcrStatus status = statusMap.get(docId);
        try {
            if (!enabled) {
                fail(status, "OCR 已在配置中关闭（app.ocr.enabled=false）");
                return;
            }
            String exe = resolveExecutable();
            if (exe == null) {
                fail(status, "OCR 引擎未就绪：未找到 tesseract 可执行文件。可安装 Tesseract，或把便携版放到程序目录 ocr/tesseract.exe 后重试");
                return;
            }
            Document doc = documentMapper.selectById(docId);
            if (doc == null) {
                fail(status, "文档不存在");
                return;
            }
            byte[] bytes = fileStorageService.read(doc.getFilePath());
            List<OcrRecord> records = new ArrayList<>();
            int total = to - from + 1;
            int done = 0;
            boolean cancelled = false;
            try (PDDocument pd = PDDocument.load(bytes)) {
                PDFRenderer renderer = new PDFRenderer(pd);
                for (int page = from; page <= to; page++) {
                    if (Boolean.TRUE.equals(cancelFlags.get(docId))) {
                        cancelled = true;
                        break;
                    }
                    status.setCurrentPage(page);
                    status.setMessage("正在识别第 " + page + " 页（" + done + "/" + total + "）");
                    BufferedImage image = renderer.renderImageWithDPI(page - 1, dpi);
                    Path tmp = Files.createTempFile("pdf-ocr-", ".png");
                    String text;
                    try {
                        ImageIO.write(image, "png", tmp.toFile());
                        text = execTesseract(tmp, exe);
                    } finally {
                        Files.deleteIfExists(tmp);
                    }
                    text = normalize(text);
                    if (!text.isBlank()) {
                        OcrRecord record = new OcrRecord();
                        record.setDocId(docId);
                        record.setPageNo(page);
                        record.setText(truncate(text, 20000));
                        record.setOcrTime(LocalDateTime.now());
                        records.add(record);
                    }
                    done++;
                    status.setDonePages(done);
                    status.setProgressPercent(total == 0 ? 0 : (int) Math.round(done * 100.0 / total));
                    status.setMessage("已识别 " + done + "/" + total + " 页");
                }
            }

            ocrRecordMapper.delete(new QueryWrapper<OcrRecord>()
                    .eq("doc_id", docId).between("page_no", from, to));
            for (OcrRecord record : records) {
                ocrRecordMapper.insert(record);
            }
            if (cancelled) {
                status.setState(OcrStatus.CANCELLED);
                status.setPageCount(records.size());
                status.setMessage("识别已取消，已完成 " + done + "/" + total + " 页，结果已保留");
            } else {
                status.setState(OcrStatus.SUCCESS);
                status.setPageCount(records.size());
                status.setProgressPercent(100);
                status.setMessage("识别完成，写入 " + records.size() + " 页文本");
            }
            status.setEndTime(LocalDateTime.now());
            logService.record(userId, cancelled ? "OCR_CANCELLED" : "OCR_SUCCESS",
                    "OCR识别" + (cancelled ? "取消" : "完成") + "：docId=" + docId
                            + "，页码 " + from + "-" + to + "，写入 " + records.size() + " 页", ip);
        } catch (Exception e) {
            log.warn("OCR 任务失败: docId={}", docId, e);
            fail(status, "识别失败：" + e.getMessage());
        } finally {
            cancelFlags.remove(docId);
        }
    }

    private void fail(OcrStatus status, String message) {
        if (status == null) {
            return;
        }
        status.setState(OcrStatus.FAILED);
        status.setMessage(message);
        status.setEndTime(LocalDateTime.now());
    }

    /**
     * 依次查找可用的 Tesseract：配置路径 → 程序目录便携版 → 常见安装路径。
     * 这样换电脑后不必手工改配置，也不会因为安装器把文件放到 D:\APPs 而误报“未安装”。
     */
    private String resolveExecutable() {
        List<String> candidates = new ArrayList<>();
        if (executable != null && !executable.isBlank() && !"auto".equalsIgnoreCase(executable)) {
            candidates.add(executable.trim());
        }
        candidates.add("./ocr/tesseract.exe");
        candidates.add("C:/Program Files/Tesseract-OCR/tesseract.exe");
        candidates.add("D:/APPs/Tesseract-OCR/tesseract.exe");
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            candidates.add(localAppData + "/Programs/Tesseract-OCR/tesseract.exe");
            candidates.add(localAppData + "/Tesseract-OCR/tesseract.exe");
        }
        for (String candidate : candidates) {
            try {
                Path path = Paths.get(candidate);
                if (Files.isRegularFile(path)) {
                    return path.toAbsolutePath().toString();
                }
            } catch (Exception ignored) {
                // 路径非法时继续尝试下一个
            }
        }
        return null;
    }

    private String execTesseract(Path image, String exe) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(exe, image.toString(), "stdout", "-l", lang);
        Path tessdata = Paths.get(exe).toAbsolutePath().getParent().resolve("tessdata");
        if (Files.isDirectory(tessdata)) {
            pb.environment().put("TESSDATA_PREFIX", tessdata.toString());
        }
        pb.redirectErrorStream(false);
        Process process = pb.start();
        String output;
        try (InputStream is = process.getInputStream()) {
            output = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (!process.waitFor(90, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Tesseract 执行超时");
        }
        return output;
    }

    private String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\r', ' ')
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
