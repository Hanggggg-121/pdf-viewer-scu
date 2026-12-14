package com.course.pdfmanager;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.awt.Desktop;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URL;

@SpringBootApplication
@MapperScan("com.course.pdfmanager.dao")
public class PdfManagerApplication {

    private static final String LOCAL_URL = "http://localhost:8080/";
    private static final String LOGIN_URL = LOCAL_URL + "?v=20261126b";

    public static void main(String[] args) {
        // 统一以程序主目录作为工作目录，保证 config/application.yml、storage、data 都落在程序目录
        System.setProperty("user.dir", com.course.pdfmanager.common.AppPaths.home().toString());
        // 双击时若系统里已有本系统实例，直接打开页面，避免"没反应"或端口占用困惑
        if (!portAvailable(8080)) {
            if (healthOk()) {
                System.out.println("检测到系统已在运行，正在打开浏览器：" + LOGIN_URL);
                openBrowser(LOGIN_URL);
                return;
            }
            System.err.println("端口 8080 已被其他程序占用，请关闭占用程序后重试。");
            return;
        }
        SpringApplication.run(PdfManagerApplication.class, args);
    }

    private static boolean portAvailable(int port) {
        try (ServerSocket socket = new ServerSocket(port)) {
            socket.setReuseAddress(true);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean healthOk() {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(LOCAL_URL + "api/health").openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(2000);
            return conn.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    public static void openBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception ignored) {
            // 继续尝试系统命令
        }
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                new ProcessBuilder("cmd", "/c", "start", "", url).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            } else {
                new ProcessBuilder("xdg-open", url).start();
            }
        } catch (Exception e) {
            System.out.println("请手动在浏览器打开：" + url);
        }
    }
}
