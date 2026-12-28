package com.shimi.gogoscrum.delivery;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeveloperFilesTest {
  @TempDir Path root;

  private Map<?, ?> extract(String name) {
    var files =
        new DeveloperFiles(null, root.toString(), "/lfs") {
          @Override
          List<Map<String, Object>> rows(long p, long issue, boolean draft, boolean design) {
            return List.of(Map.of("id", 1L, "name", name, "full_path", "/projects/42/" + name));
          }
        };
    return (Map<?, ?>) files.excerpt(42, 77, 1, true);
  }

  @Test
  void docxParagraphAndTable() throws Exception {
    Path directory = Files.createDirectories(root.resolve("projects/42"));
    try (var doc = new XWPFDocument();
        var output = Files.newOutputStream(directory.resolve("test.docx"))) {
      doc.createParagraph().createRun().setText("积分商城");
      doc.createTable(1, 1).getRow(0).getCell(0).setText("核对日期边界");
      doc.write(output);
    }
    var result = extract("test.docx");
    assertEquals(true, result.get("complete"));
    assertTrue(result.get("chunks").toString().contains("积分商城"));
    assertTrue(result.get("chunks").toString().contains("核对日期边界"));
  }

  @Test
  void pdfBlankPageIsNotComplete() throws Exception {
    Path dir = Files.createDirectories(root.resolve("projects/42"));
    try (var pdf = new PDDocument()) {
      var page = new PDPage();
      pdf.addPage(page);
      try (var stream = new PDPageContentStream(pdf, page)) {
        stream.beginText();
        stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
        stream.newLineAtOffset(80, 700);
        stream.showText("SHOP-12");
        stream.endText();
      }
      pdf.addPage(new PDPage());
      pdf.save(dir.resolve("test.pdf").toFile());
    }
    var result = extract("test.pdf");
    assertEquals(false, result.get("complete"));
    assertTrue(result.get("chunks").toString().contains("SHOP-12"));
  }

  @Test
  void blockBoundariesAndTruncation() {
    assertEquals("范围\n依据", DeveloperApi.plain("<p>范围</p><p>依据</p>"));
    var segments = new DeveloperFiles.Segments();
    segments.add("1", "a".repeat(20001));
    assertFalse(segments.complete);
    assertEquals(20000, segments.chunks.getFirst().get("text").length());
  }
}
