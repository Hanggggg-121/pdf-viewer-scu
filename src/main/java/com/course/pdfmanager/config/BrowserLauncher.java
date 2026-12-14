package com.course.pdfmanager.config;

import com.course.pdfmanager.PdfManagerApplication;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动完成后自动打开浏览器，双击 EXE 即可直接进入登录页。
 */
@Slf4j
@Component
public class BrowserLauncher {

    @Value("${app.open-browser:true}")
    private boolean openBrowser;

    @Value("${server.port:8080}")
    private int port;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        String url = "http://localhost:" + port + "/?v=20261126b";
        log.info("系统已启动：{}", url);
        if (!openBrowser || "1".equals(System.getenv("PDF_MANAGER_NO_BROWSER"))) {
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(800);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            PdfManagerApplication.openBrowser(url);
        }, "open-browser");
        thread.setDaemon(true);
        thread.start();
    }
}
