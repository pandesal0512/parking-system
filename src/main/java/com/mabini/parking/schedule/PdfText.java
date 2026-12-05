package com.mabini.parking.schedule;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.util.List;

/** Pulls the text out of a PDF. The portal's registration card has a real text layer, so no OCR is needed. */
final class PdfText {

    private static final int MAX_PAGES = 5;

    private PdfText() {
    }

    /**
     * The text read two ways (by position on the page, and in the order the PDF stores it). The parser tries
     * both, because a different PDF producer can order the words differently.
     */
    static List<String> extract(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (document.getNumberOfPages() > MAX_PAGES) {
                throw new IOException("Too many pages for a registration card.");
            }
            PDFTextStripper byPosition = new PDFTextStripper();
            byPosition.setSortByPosition(true);
            PDFTextStripper inFileOrder = new PDFTextStripper();
            return List.of(byPosition.getText(document), inFileOrder.getText(document));
        }
    }
}
