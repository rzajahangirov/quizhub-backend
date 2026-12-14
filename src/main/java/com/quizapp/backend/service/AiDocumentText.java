package com.quizapp.backend.service;

import com.quizapp.backend.exception.BusinessRuleException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.web.multipart.MultipartFile;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Writer;
import java.util.Locale;
import java.util.zip.ZipInputStream;

public final class AiDocumentText {
    private static final int LIMIT = 25_000;

    private AiDocumentText() {}

    public static String read(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024) {
            throw new BusinessRuleException("Upload a PDF or DOCX up to 10 MB");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        try {
            String text;
            if (name.endsWith(".pdf")) {
                text = pdf(file.getBytes());
            } else if (name.endsWith(".docx")) {
                text = docx(file.getBytes());
            } else {
                throw new BusinessRuleException("Only PDF and DOCX are supported");
            }
            if (text.isBlank()) {
                throw new BusinessRuleException("No extractable text was found in the document");
            }
            return text.strip();
        } catch (IOException | XMLStreamException e) {
            throw new BusinessRuleException("The document is unreadable or exceeds the extraction limits");
        }
    }

    private static String pdf(byte[] file) throws IOException {
        try (var document = Loader.loadPDF(file)) {
            if (document.isEncrypted() || document.getNumberOfPages() > 50) {
                throw new BusinessRuleException("PDF must be unencrypted and contain at most 50 pages");
            }
            var text = new StringBuilder();
            var writer = new Writer() {
                @Override
                public void write(char[] buffer, int offset, int length) throws IOException {
                    if (text.length() + length > LIMIT) {
                        throw new IOException("Text extraction limit");
                    }
                    text.append(buffer, offset, length);
                }
                @Override public void flush() {}
                @Override public void close() {}
            };
            new PDFTextStripper().writeText(document, writer);
            return text.toString();
        }
    }

    private static String docx(byte[] file) throws IOException, XMLStreamException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            int remaining = 20 * 1024 * 1024;
            for (int entries = 0; entries < 128; entries++) {
                var entry = zip.getNextEntry();
                if (entry == null) {
                    break;
                }
                byte[] content = zip.readNBytes(remaining + 1);
                remaining -= content.length;
                if (remaining < 0) {
                    throw new IOException("DOCX extraction limit");
                }
                if (entry.getName().equals("word/document.xml")) {
                    return paragraphs(content);
                }
            }
            throw new IOException("DOCX content is missing");
        }
    }

    private static String paragraphs(byte[] xml) throws XMLStreamException {
        var factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var parser = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
        try {
            var out = new StringBuilder();
            while (parser.hasNext()) {
                int event = parser.next();
                if (event != XMLStreamConstants.START_ELEMENT) {
                    continue;
                }
                if (parser.getLocalName().equals("p")) {
                    out.append('\n');
                }
                if (parser.getLocalName().equals("t") && parser.getNamespaceURI() != null
                        && parser.getNamespaceURI().equals("http://schemas.openxmlformats.org/wordprocessingml/2006/main")) {
                    out.append(parser.getElementText());
                }
                if (out.length() > LIMIT) {
                    throw new XMLStreamException("Text extraction limit");
                }
            }
            return out.toString();
        } finally {
            parser.close();
        }
    }
}
