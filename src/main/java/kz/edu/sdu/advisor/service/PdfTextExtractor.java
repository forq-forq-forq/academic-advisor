package kz.edu.sdu.advisor.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Extracts full Unicode text (Russian, English, Kazakh, CIDFont/TCPDF) from PDF files
 * using Apache PDFBox, with a UTF-8 plain-text fallback for non-PDF text uploads.
 */
@Slf4j
@Component
public class PdfTextExtractor {

    public String extractText(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }

        if (looksLikePdf(bytes)) {
            try (PDDocument document = Loader.loadPDF(bytes)) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(true);
                stripper.setLineSeparator("\n");
                String text = stripper.getText(document);
                if (text != null && !text.isBlank()) {
                    return text;
                }
            } catch (Exception ex) {
                log.warn("PDFBox extraction failed ({}), falling back to text decoding", ex.getMessage());
            }
        }

        return new String(bytes, StandardCharsets.UTF_8);
    }

    private boolean looksLikePdf(byte[] bytes) {
        int probeLen = Math.min(bytes.length, 1024);
        String header = new String(bytes, 0, probeLen, StandardCharsets.ISO_8859_1);
        return header.contains("%PDF");
    }
}
