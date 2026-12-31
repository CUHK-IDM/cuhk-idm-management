package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.require;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.shimi.gsf.core.exception.BaseServiceException;
import java.io.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.web.multipart.MultipartFile;

/** Technologies describe design decisions. Runtime services remain separate for capacity planning. */
final class TechnologyCatalog {
  static final String WEB = "Web应用", LOCAL = "本地应用";
  static final Map<String,List<String>> CATEGORIES = Map.of(
      WEB, List.of("交付架构","Web 前端","后端服务","身份与权限","数据存储","数字员工","模型与 Agent",
          "用量与成本","企业知识与数据","企业业务集成","工程与运维"),
      LOCAL, List.of("交付架构","桌面界面","运行与隔离","账号与连接","本地数据","模型与 Agent","桌面自动化","任务调度","工程与交付"));
  static final String[] FIELDS = {"platform","category","module","web","windows","mac","note","reference","url"};
  private static final Set<String> ALLOWED = Set.of(FIELDS);
  private static final int LIMIT = 500;
  // Accept only literal HYPERLINK("https://…","title") references. Never evaluate Excel expressions.
  private static final java.util.regex.Pattern REFERENCE = java.util.regex.Pattern.compile(
      "(?i)HYPERLINK\\s*\\(\\s*\"(https?://[^\"\\s]+)\"\\s*[,;]\\s*\"((?:[^\"]|\"\")*)\"\\s*\\)");

  private static String compact(String label) {
    return label.replaceAll("[\\s　]+","").replace('（','(').replace('）',')').toLowerCase(Locale.ROOT);
  }

  private static String field(String header) {
    return switch (compact(header)) {
      case "分类","技术分类" -> "category";
      case "技术模块","模块" -> "module";
      case "web应用技术选型","web技术选型","技术选型","web","web应用" -> "web";
      case "windows","windows技术选型" -> "windows";
      case "mac(macos)","macos","mac" -> "mac";
      case "实施要点与适用条件","实施要点","说明" -> "note";
      case "参考文档","参考资料" -> "reference";
      case "参考链接","文档链接" -> "url";
      default -> "";
    };
  }

  static List<String> key(JsonNode t) {
    return List.of(t.path("platform").asText(), t.path("category").asText(),
        t.path("module").asText().strip().toLowerCase(Locale.ROOT));
  }

  static void check(JsonNode rows) {
    if (rows.isMissingNode()) return;
    require(rows.isArray() && rows.size()<=LIMIT, "技术选型最多 500 项");
    var seen = new HashSet<List<String>>();
    int n=0;
    for (var row : rows) checkRow(row, "技术选型第 "+(++n)+" 项",seen);
  }

  private static void checkRow(JsonNode t, String at, Set<List<String>> seen) {
    require(t.isObject(), at+" 内容无效");
    t.fields().forEachRemaining(e -> require(ALLOWED.contains(e.getKey()) && e.getValue().isTextual(), at+" 字段无效"));
    String platform=t.path("platform").asText();
    require(CATEGORIES.getOrDefault(platform,List.of()).contains(t.path("category").asText()),at+" 分类不在该应用的目录内");
    require(!t.path("module").asText().isBlank() && t.path("module").asText().length()<=100,at+" 请填写技术模块，最多 100 字");
    boolean web=!t.path("web").asText().isBlank();
    boolean local=!t.path("windows").asText().isBlank() || !t.path("mac").asText().isBlank();
    require(WEB.equals(platform) ? web && !local : local && !web, at+" 请填写对应平台的选型，本地应用至少填写一个系统");
    String url=t.path("url").asText("");
    require(url.isEmpty() || ResourceApi.address(url),at+" 参考链接须为不含参数和凭据的 HTTP 或 HTTPS 地址");
    require(seen.add(key(t)), at+" 与前面的分类及技术模块重复");
  }

  static ArrayNode merged(JsonNode before, ArrayNode incoming) {
    var all = new LinkedHashMap<List<String>,JsonNode>();
    for (var t : before) all.put(key(t),t);
    for (var t : incoming) all.put(key(t),t);
    return JsonNodeFactory.instance.arrayNode().addAll(all.values());
  }

  static byte[] bytes(MultipartFile file) {
    require(file!=null && !file.isEmpty() && file.getSize()<=5*1024*1024
        && Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT).endsWith(".xlsx"),
        "请选择 5 MiB 以内的 .xlsx 文件");
    try { return file.getBytes(); }
    catch (IOException ex) { throw new UncheckedIOException(ex); }
  }

  // Bound expanded input before POI builds its object model. No macros, formula evaluation or external requests.
  static ArrayNode parse(byte[] bytes) {
    var rows=JsonNodeFactory.instance.arrayNode();
    var seen=new HashSet<List<String>>();
    try {
      try (var zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
        byte[] buf=new byte[8192];
        int entries=0, size=0;
        for (var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry()) {
          require(++entries<=300 && !entry.getName().toLowerCase(Locale.ROOT).endsWith("vbaproject.bin"),"请使用不含宏的标准工作簿");
          for(int n;(n=zip.read(buf))!=-1;) require((size+=n)<=16*1024*1024,"Excel 解压后过大，请精简后上传");
        }
        require(entries>0,"无法识别 Excel 文件");
      }
      try (var book=new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
        require(book.getNumberOfSheets()<=10,"工作表数量过多，请只保留技术选型表");
        DataFormatter fmt=new DataFormatter(Locale.ROOT);
        for (int i=0;i<book.getNumberOfSheets();i++) {
          if (book.isSheetHidden(i) || book.isSheetVeryHidden(i)) continue;
          readSheet(book.getSheetAt(i),fmt,rows,seen);
        }
      }
    } catch (BaseServiceException e) { throw e; }
    catch (IOException | RuntimeException e) { require(false,"无法解析工作簿，请检查格式、损坏或加密情况"); }
    require(!rows.isEmpty(),"未识别到技术选型，请检查工作表及表头");
    check(rows);
    ResourceApi.inspect(rows,1);
    return rows;
  }

  private static void readSheet(Sheet sheet,DataFormatter fmt,ArrayNode rows,Set<List<String>> seen) {
    if(sheet.getPhysicalNumberOfRows()==0) return;
    String name=sheet.getSheetName();
    Map<Integer,String> columns=new LinkedHashMap<>();
    String platform=null;
    require(sheet.getLastRowNum()<2000,name+" 行数过多，请清理空白行");
    for (Row row : sheet) {
      String at=name+" 第 "+(row.getRowNum()+1)+" 行";
      if(platform==null) {
        if (row.getRowNum()>=10) break;
        columns.clear();
        for (Cell c : row) {
          String field=field(fmt.formatCellValue(c));
          if (!field.isEmpty()) {
            require(!columns.containsValue(field),at+" 存在重复表头");
            columns.put(c.getColumnIndex(),field);
          }
        }
        if (!columns.values().containsAll(List.of("category","module"))) continue;
        boolean web=columns.containsValue("web");
        boolean local=columns.containsValue("windows") || columns.containsValue("mac");
        require(web!=local,at+" 需要 Web 应用技术选型列，或 Windows、macOS 列");
        platform=web ? WEB : LOCAL;
        continue;
      }
      var t=JsonNodeFactory.instance.objectNode();
      for(var col:columns.entrySet()) {
        Cell c=row.getCell(col.getKey());
        if(c==null) continue;
        if (c.getCellType()==CellType.FORMULA && col.getValue().equals("reference")) {
          var ref=REFERENCE.matcher(c.getCellFormula().strip());
          require(ref.matches() && !columns.containsValue("url"),at+" 参考文档仅支持文本或固定网址的 HYPERLINK");
          t.put("reference",ref.group(2).replace("\"\"","\""));
          t.put("url",ref.group(1));
          continue;
        }
        require(c.getCellType()!=CellType.FORMULA && c.getCellType()!=CellType.ERROR,at+" 请将公式或错误值改成文本");
        String text=fmt.formatCellValue(c).strip();
        if (text.isEmpty()) continue;
        if (col.getValue().equals("category")) {
          String match=compact(text);
          text=CATEGORIES.get(platform).stream().filter(k -> compact(k).equals(match)).findFirst().orElse(text);
        }
        t.put(col.getValue(),text);
        if(col.getValue().equals("reference") && c.getHyperlink()!=null && !columns.containsValue("url"))
          t.put("url",c.getHyperlink().getAddress());
      }
      if(t.isEmpty()) continue;
      t.put("platform",platform);
      checkRow(t,at,seen);
      require(rows.size()<LIMIT,"单次最多导入 500 项");
      rows.add(t);
    }
    require(platform!=null,name+" 前 10 行缺少「分类」「技术模块」表头");
  }
}
