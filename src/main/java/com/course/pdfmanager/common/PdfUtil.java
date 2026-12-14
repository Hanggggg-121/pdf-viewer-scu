package com.course.pdfmanager.common;

import com.course.pdfmanager.dto.PdfInfo;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Calendar;

/**
 * PDF 解析工具：页数、基础元数据与逐页文本。
 */
public final class PdfUtil {

    private PdfUtil() {
    }

    public static PdfInfo parse(byte[] bytes) throws IOException {
        try (PDDocument doc = PDDocument.load(bytes)) {
            PdfInfo info = new PdfInfo();
            int pages = doc.getNumberOfPages();
            info.setPageCount(pages);

            PDDocumentInformation di = doc.getDocumentInformation();
            info.setTitle(di.getTitle());
            info.setAuthor(di.getAuthor());
            info.setSubject(di.getSubject());
            info.setCreator(di.getCreator());
            Calendar created = di.getCreationDate();
            if (created != null) {
                info.setCreationDate(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(created.getTime()));
            }

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            for (int i = 1; i <= pages; i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                String text;
                try {
                    text = stripper.getText(doc);
                } catch (Exception e) {
                    text = "";
                }
                info.getPageTexts().put(i, text == null ? "" : text.trim());
            }
            return info;
        }
    }
}
