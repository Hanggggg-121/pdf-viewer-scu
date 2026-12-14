package com.course.pdfmanager.service;

import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 大文件分片上传：2MB 一片，已上传分片落盘保留，网络中断后可查询已传分片继续上传（断点续传）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChunkUploadService {

    public static final int CHUNK_SIZE = 2 * 1024 * 1024;
    private static final Pattern UPLOAD_ID = Pattern.compile("^[a-f0-9]{32}-\\d+$");

    private final DocumentService documentService;

    @Value("${app.upload.max-size-mb:200}")
    private int maxSizeMb;

    @Value("${app.chunk.dir:./data/chunks}")
    private String chunkDir;

    public Map<String, Object> init(String fileName, long fileSize, String hash) {
        if (!StringUtils.hasText(fileName) || !fileName.toLowerCase().endsWith(".pdf")) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "仅支持PDF格式文件上传");
        }
        if (fileSize <= 0) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "文件内容为空，请重新选择");
        }
        if (fileSize > (long) maxSizeMb * 1024 * 1024) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, "文件大小超出上限（" + maxSizeMb + "MB）");
        }
        if (!StringUtils.hasText(hash) || !hash.matches("^[a-fA-F0-9]{32}$")) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "缺少合法的文件校验值");
        }
        String uploadId = hash.toLowerCase() + "-" + fileSize;
        Path dir = dirOf(uploadId);
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.STORAGE_FAILED, "无法创建分片目录");
        }
        int total = (int) ((fileSize + CHUNK_SIZE - 1) / CHUNK_SIZE);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("uploadId", uploadId);
        result.put("chunkSize", CHUNK_SIZE);
        result.put("totalChunks", total);
        result.put("uploaded", uploadedIndexes(dir));
        return result;
    }

    public Map<String, Object> saveChunk(String uploadId, int index, MultipartFile chunk) {
        if (!UPLOAD_ID.matcher(uploadId == null ? "" : uploadId).matches()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "上传标识不合法");
        }
        Path dir = dirOf(uploadId);
        if (!Files.exists(dir)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "上传任务不存在或已过期");
        }
        if (chunk == null || chunk.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "分片内容为空");
        }
        if (index < 0 || index > 1000) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "分片序号不合法");
        }
        Path target = dir.resolve("chunk-" + index + ".part");
        try {
            Path tmp = dir.resolve("chunk-" + index + ".tmp");
            try (InputStream in = chunk.getInputStream()) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.STORAGE_FAILED, "分片写入失败：" + e.getMessage());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("uploadId", uploadId);
        result.put("index", index);
        result.put("uploaded", uploadedIndexes(dir));
        return result;
    }

    public Map<String, Object> status(String uploadId) {
        if (!UPLOAD_ID.matcher(uploadId == null ? "" : uploadId).matches()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "上传标识不合法");
        }
        Path dir = dirOf(uploadId);
        if (!Files.exists(dir)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "上传任务不存在或已过期");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("uploadId", uploadId);
        result.put("chunkSize", CHUNK_SIZE);
        result.put("uploaded", uploadedIndexes(dir));
        return result;
    }

    public Map<String, Object> complete(String uploadId, String fileName, long fileSize, String md5,
                                        Integer categoryId, List<Integer> tagIds, List<String> tagNames,
                                        String remark, SessionUser user, String ip) {
        status(uploadId);
        Path dir = dirOf(uploadId);
        List<Integer> uploaded = uploadedIndexes(dir);
        int total = (int) ((fileSize + CHUNK_SIZE - 1) / CHUNK_SIZE);
        if (uploaded.size() < total) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "分片未全部上传，已完成 " + uploaded.size() + "/" + total + "，请继续上传");
        }
        byte[] assembled = new byte[(int) fileSize];
        int offset = 0;
        try {
            for (int i = 0; i < total; i++) {
                byte[] part = Files.readAllBytes(dir.resolve("chunk-" + i + ".part"));
                if (offset + part.length > assembled.length) {
                    throw new BusinessException(ErrorCode.FILE_CORRUPTED, "分片总大小超过文件大小");
                }
                System.arraycopy(part, 0, assembled, offset, part.length);
                offset += part.length;
            }
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.STORAGE_FAILED, "合并分片失败：" + e.getMessage());
        }
        if (offset != fileSize) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "分片合并后大小不一致，请重新上传");
        }
        String actual = DigestUtils.md5DigestAsHex(assembled);
        if (StringUtils.hasText(md5) && !actual.equalsIgnoreCase(md5)) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "文件校验失败（MD5 不一致），请重新上传");
        }
        Map<String, Object> result = documentService.saveBytes(assembled, fileName, categoryId, tagIds,
                tagNames, remark, user, ip);
        clean(dir);
        return result;
    }

    public void cancel(String uploadId) {
        if (UPLOAD_ID.matcher(uploadId == null ? "" : uploadId).matches()) {
            clean(dirOf(uploadId));
        }
    }

    private Path dirOf(String uploadId) {
        return com.course.pdfmanager.common.AppPaths.resolve(chunkDir).resolve(uploadId);
    }

    private List<Integer> uploadedIndexes(Path dir) {
        List<Integer> indexes = new ArrayList<>();
        if (!Files.exists(dir)) {
            return indexes;
        }
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(p -> p.getFileName().toString().matches("chunk-\\d+\\.part"))
                    .forEach(p -> {
                        String name = p.getFileName().toString();
                        indexes.add(Integer.parseInt(name.substring(6, name.length() - 5)));
                    });
        } catch (IOException e) {
            log.warn("读取分片目录失败: {}", dir, e);
        }
        indexes.sort(Integer::compareTo);
        return indexes;
    }

    private void clean(Path dir) {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> stream = Files.list(dir)) {
            stream.forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
            Files.deleteIfExists(dir);
        } catch (IOException e) {
            log.warn("清理分片目录失败: {}", dir, e);
        }
    }
}
