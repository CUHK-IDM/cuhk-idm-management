package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.stream.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.*;

@Service
class DeveloperFiles {
  final Delivery d;
  final Path base;
  final String prefix;

  DeveloperFiles(
      Delivery d,
      @Value("${file.local.dir.base}") String base,
      @Value("${file.local.url.prefix}") String prefix) {
    this.d = d;
    this.base = Path.of(base).toAbsolutePath().normalize();
    this.prefix = prefix;
  }

  @Scheduled(fixedDelay = 3600000)
  public void cleanup() {
    if (!ScheduledJobOwner.active()) return;
    d.db.update("DELETE FROM developer_attachment WHERE expires_ms<?", System.currentTimeMillis());
    d.db.update("DELETE FROM developer_receipt WHERE created_at<DATE_SUB(NOW(),INTERVAL 90 DAY)");
  }

  Map<String, Object> stage(long p, long issue, String name, byte[] bytes) {
    require(
        name.matches(
            "(?i)[^/\\\\\\p{Cntrl}]+\\.(pdf|docx|txt|md|png|jpe?g|webp|csv|xlsx|pptx|zip)"),
        "请上传支持的文档、图片或 ZIP");
    long id = SnowflakeIdGenerator.nextId(), expires = System.currentTimeMillis() + 86400000L;
    require(
        d.count("SELECT COUNT(*) FROM developer_attachment WHERE user_id=?", d.uid()) < 40,
        "暂存附件过多，请先完成录入");
    d.db.update(
        "INSERT INTO developer_attachment(id,user_id,project_id,issue_id,name,expires_ms,payload)"
            + " VALUES(?,?,?,?,?,?,?)",
        id,
        d.uid(),
        p,
        issue,
        name,
        expires,
        bytes);
    return Map.of(
        "fileId", "" + id, "name", name, "expiresAt", Instant.ofEpochMilli(expires).toString());
  }

  void attach(long p, long issue, List<Long> ids) {
    for (long id : ids) {
      var list =
          d.db.queryForList(
              "SELECT name,payload FROM developer_attachment WHERE id=? AND project_id=? AND"
                  + " issue_id=? AND user_id=? AND expires_ms>? FOR UPDATE",
              id,
              p,
              issue,
              d.uid(),
              System.currentTimeMillis());
      require(!list.isEmpty(), "附件已过期、已使用或不属于当前记录");
      var row = list.getFirst();
      String name = row.get("name").toString(),
          ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
      String relative = "/projects/" + p + "/issue_attachment/" + UUID.randomUUID() + "." + ext;
      Path target = base.resolve(relative.substring(1));
      byte[] bytes = (byte[]) row.get("payload");
      try {
        Files.createDirectories(target.getParent());
        allow(target.getParent().toRealPath().startsWith(base.toRealPath()));
        Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
              public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK)
                  try {
                    Files.deleteIfExists(target);
                  } catch (IOException e) {
                    throw new UncheckedIOException(e);
                  }
              }
            });
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      String type =
          switch (ext) {
            case "pdf" -> "PDF";
            case "docx" -> "WORD";
            case "xlsx" -> "EXCEL";
            case "pptx" -> "PPT";
            case "zip" -> "ZIP";
            case "png", "jpg", "jpeg", "webp" -> "IMAGE";
            default -> "OTHER";
          };
      d.db.update(
          """
INSERT INTO file(id,project_id,name,folder,full_path,url_prefix,type,target_type,size,storage_provider,created_by_user_id,updated_by_user_id)
VALUES(?,?,?,0,?,?,?,'ISSUE_ATTACHMENT',?,'LOCAL',?,?)
""",
          id,
          p,
          name,
          relative,
          prefix,
          type,
          bytes.length,
          d.uid(),
          d.uid());
      d.db.update("DELETE FROM developer_attachment WHERE id=?", id);
    }
  }

  List<Map<String, Object>> rows(long p, long issue, boolean draft, boolean design) {
    return d.db.queryForList(
        """
SELECT DISTINCT f.id,f.name,f.full_path,src.origin FROM file f JOIN (
  SELECT file_id,'requirement' origin FROM issue_file WHERE issue_id=?
  UNION ALL
  SELECT df.file_id,'design' origin FROM requirement_design_file df JOIN requirement_design v ON v.id=df.design_id
  JOIN issue i ON i.id=v.requirement_id
  WHERE v.project_id=? AND i.id=? AND ? AND ((v.state='APPROVED' AND v.version=i.design_version)
    OR (? AND v.version=(SELECT MAX(x.version) FROM requirement_design x WHERE x.requirement_id=i.id)))
) src ON f.id=src.file_id WHERE f.project_id=? AND f.folder=0
""",
        issue,
        p,
        issue,
        design,
        draft,
        p);
  }

  List<Map<String, Object>> list(long p, long issue, boolean draft, boolean plan) {
    var items = new ArrayList<Map<String, Object>>();
    for (var row : rows(p, issue, draft, draft || plan)) {
      String state =
          row.get("name").toString().matches("(?i).*\\.(txt|md|docx|pdf)")
              ? "ready"
              : "unsupported";
      items.add(
          Map.of(
              "fileId",
              "" + row.get("id"),
              "name",
              row.get("name"),
              "source",
              row.get("origin"),
              "state",
              state,
              "required",
              true));
    }
    return items;
  }

  Object excerpt(long p, long issue, long fileId, boolean draft) {
    var file =
        rows(p, issue, draft, true).stream()
            .filter(r -> num(r.get("id")) == fileId)
            .findFirst()
            .orElseThrow(DeveloperApi::missing);
    String path = Objects.toString(file.get("full_path"), "");
    allow(path.startsWith("/projects/" + p + "/"));
    var segments = new Segments();
    try {
      Path target = base.resolve(path.substring(1)).toRealPath();
      allow(
          target.startsWith(base.resolve("projects/" + p).toRealPath())
              && target.startsWith(base.toRealPath()));
      require(Files.size(target) <= 20L * 1024 * 1024, "文件超出 20 MiB");
      String name = file.get("name").toString().toLowerCase(Locale.ROOT);
      if (name.endsWith(".pdf")) {
        try (var pdf = Loader.loadPDF(target.toFile())) {
          require(!pdf.isEncrypted() && pdf.getNumberOfPages() <= 100, "仅支持未加密且不超过 100 页的 PDF");
          var reader = new PDFTextStripper();
          for (int i = 1; i <= pdf.getNumberOfPages(); i++) {
            reader.setStartPage(i);
            reader.setEndPage(i);
            String page = reader.getText(pdf);
            if (page.isBlank()) segments.complete = false;
            segments.add("第 " + i + " 页", page);
          }
        }
      } else if (name.endsWith(".docx")) docx(target, segments);
      else if (name.endsWith(".txt") || name.endsWith(".md")) {
        try (var reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
          String line;
          int i = 0;
          while ((line = reader.readLine()) != null) {
            segments.add("第 " + (++i) + " 行", line);
            if (segments.full()) break;
          }
        }
      } else segments.complete = false;
    } catch (IOException | XMLStreamException e) {
      throw new ApiProblem(422, "PARSE_FAILED", "", "文档无法读取，请检查文件或提供文字版本");
    }
    return Map.of(
        "fileId",
        "" + fileId,
        "chunks",
        segments.chunks,
        "complete",
        segments.complete && !segments.chunks.isEmpty());
  }

  // 只解析正文的段落和单元格文本，不加载宏、外部关系或嵌入对象。
  static void docx(Path file, Segments segments) throws IOException, XMLStreamException {
    try (var zip = new ZipFile(file.toFile())) {
      var entry = zip.getEntry("word/document.xml");
      require(
          entry != null && entry.getSize() >= 0 && entry.getSize() <= 8 * 1024 * 1024,
          "DOCX 正文过大或格式错误");
      var factory = XMLInputFactory.newFactory();
      factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
      factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
      try (var input = zip.getInputStream(entry)) {
        var xml = factory.createXMLStreamReader(input);
        var line = new StringBuilder();
        int i = 0;
        while (xml.hasNext() && !segments.full()) {
          int event = xml.next();
          if (event == XMLStreamConstants.START_ELEMENT) {
            switch (xml.getLocalName()) {
              case "t" -> line.append(xml.getElementText());
              case "tab", "br" -> line.append(' ');
              case "drawing", "object", "pict", "altChunk" -> segments.complete = false;
            }
          } else if (event == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("p")) {
            segments.add("第 " + (++i) + " 段", line.toString());
            line.setLength(0);
          }
        }
        xml.close();
      }
    }
  }

  static class Segments {
    final List<Map<String, String>> chunks = new ArrayList<>();
    boolean complete = true;

    boolean full() {
      if (chunks.size() < 100) return false;
      complete = false;
      return true;
    }

    void add(String location, String value) {
      if (value.isBlank() || full()) return;
      if (value.length() > 20000) complete = false;
      chunks.add(
          Map.of(
              "location", location, "text", value.substring(0, Math.min(20000, value.length()))));
    }
  }
}
