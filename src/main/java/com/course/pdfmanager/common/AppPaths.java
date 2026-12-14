package com.course.pdfmanager.common;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 统一解析程序主目录：打包成 EXE 后以 EXE 所在目录为准，避免相对路径落到 System32。
 */
public final class AppPaths {

    private AppPaths() {
    }

    public static Path home() {
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null && !appPath.isBlank()) {
            return Paths.get(appPath).toAbsolutePath().normalize().getParent();
        }
        return Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
    }

    public static Path resolve(String configured) {
        Path path = Paths.get(configured);
        return path.isAbsolute() ? path.normalize() : home().resolve(path).normalize();
    }
}
