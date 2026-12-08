package ai.documind.worker;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.tika.Tika;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.junit.jupiter.api.Test;

/**
 * DM-001 smoke: Tika 3.x detects and extracts PDF, DOCX and TXT on Java 25. Fixtures are generated
 * in-test so no binary files are committed.
 */
class TikaExtractionSmokeTest {

  private final Tika tika = new Tika();

  @Test
  void extractsMultiPagePdf() throws Exception {
    byte[] pdf = pdf("Termination notice is thirty days.", "Liability is capped at fees paid.");

    assertThat(tika.detect(pdf)).isEqualTo("application/pdf");
    Metadata metadata = new Metadata();
    String text = parse(pdf, metadata);
    assertThat(text).contains("Termination notice is thirty days.");
    assertThat(text).contains("Liability is capped at fees paid.");
    assertThat(metadata.get("xmpTPg:NPages")).isEqualTo("2");
  }

  @Test
  void extractsDocx() throws Exception {
    byte[] docx;
    try (var doc = new XWPFDocument();
        var out = new ByteArrayOutputStream()) {
      doc.createParagraph().createRun().setText("Supplier shall deliver monthly reports.");
      doc.write(out);
      docx = out.toByteArray();
    }

    assertThat(tika.detect(docx))
        .isEqualTo("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    assertThat(parse(docx, new Metadata())).contains("Supplier shall deliver monthly reports.");
  }

  @Test
  void extractsUtf8Text() throws Exception {
    byte[] txt = "Payment due within 30 days – net terms.".getBytes(StandardCharsets.UTF_8);
    Metadata metadata = new Metadata();
    metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, "terms.txt");
    assertThat(parse(txt, metadata)).contains("Payment due within 30 days – net terms.");
  }

  private static String parse(byte[] bytes, Metadata metadata) throws Exception {
    var handler = new BodyContentHandler(100_000);
    new AutoDetectParser()
        .parse(new ByteArrayInputStream(bytes), handler, metadata, new ParseContext());
    return handler.toString();
  }

  private static byte[] pdf(String... pages) throws Exception {
    try (var doc = new PDDocument();
        var out = new ByteArrayOutputStream()) {
      var font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
      for (String line : pages) {
        var page = new PDPage();
        doc.addPage(page);
        try (var content = new PDPageContentStream(doc, page)) {
          content.beginText();
          content.setFont(font, 12);
          content.newLineAtOffset(72, 700);
          content.showText(line);
          content.endText();
        }
      }
      doc.save(out);
      return out.toByteArray();
    }
  }
}
