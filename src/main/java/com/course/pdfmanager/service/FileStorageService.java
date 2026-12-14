package com.course.pdfmanager.service;

import com.course.pdfmanager.common.AppPaths;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 文件落盘与读取：原件按 md5 命名，历史版本按文档编号分目录。
 */
@Slf4j
@Service
public class FileStorageService {

    @Value("${app.storage.dir}")
    private String storageDir;

    private Path root;
    private Path mainDir;
    private Path versionDir;

    @PostConstruct
    public void init() {
        root = AppPaths.resolve(storageDir);
        mainDir = root.resolve("main");
        versionDir = root.resolve("versions");
        try {
            Files.createDirectories(mainDir);
            Files.createDirectories(versionDir);
            log.info("文件存储根目录: {}", root);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建文件存储目录: " + root, e);
        }
    }

    public String saveOriginal(byte[] bytes, String md5) {
        String month = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        Path dir = mainDir.resolve(month);
        Path target = dir.resolve(md5 + ".pdf");
        try {
            Files.createDirectories(dir);
            if (!Files.exists(target)) {
                Files.write(target, bytes);
            }
            return target.toString();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.STORAGE_FAILED, "文件存储失败：" + e.getMessage());
        }
    }

    public String saveVersion(byte[] bytes, Integer docId, int versionNo) {
        Path dir = versionDir.resolve(String.valueOf(docId));
        Path target = dir.resolve("v" + versionNo + ".pdf");
        try {
            Files.createDirectories(dir);
            Files.write(target, bytes);
            return target.toString();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.STORAGE_FAILED, "版本文件存储失败：" + e.getMessage());
        }
    }

    public byte[] read(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档文件不存在");
        }
        Path path = Paths.get(storedPath);
        if (!Files.exists(path)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档文件已丢失，请联系管理员");
        }
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.STORAGE_FAILED, "文件读取失败：" + e.getMessage());
        }
    }

    public long sizeOf(String storedPath) {
        try {
            return Files.size(Paths.get(storedPath));
        } catch (IOException e) {
            return 0L;
        }
    }

    public void deleteQuietly(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(storedPath));
        } catch (IOException e) {
            log.warn("删除文件失败: {}", storedPath, e);
        }
    }

    public Path getRoot() {
        return root;
    }
}
