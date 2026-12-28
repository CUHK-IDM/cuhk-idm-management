package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class FileAccess {
  private final Delivery d;
  private final Path base;

  public FileAccess(Delivery d, @Value("${file.local.dir.base}") String root) {
    this.d = d;
    this.base = Path.of(root).toAbsolutePath().normalize();
  }

  @GetMapping("/lfs/**")
  public ResponseEntity<FileSystemResource> download(HttpServletRequest req)
      throws java.io.IOException {
    String path = req.getRequestURI().substring(4);
    var file = base.resolve(path.substring(1)).normalize();
    allow(
        file.startsWith(base)
            && Files.isRegularFile(file)
            && file.toRealPath().startsWith(base.toRealPath()));
    String[] parts = path.split("/");
    if (parts.length == 5 && "projects".equals(parts[1])) {
      long p = Long.parseLong(parts[2]);
      String role = d.role(p, d.uid());
      allow(!role.isEmpty());
      // A copied direct download URL must not bypass the formal-member check.
      if ("GUEST".equals(role) && "project_file".equals(parts[3])
          && parts[4].toLowerCase(Locale.ROOT).endsWith(".env"))
        allow(!d.any("SELECT 1 FROM project WHERE id=? AND code='MGL'", p));
    } else allow(parts.length == 3 && parts[1].equals("user_avatar"));
    String type = Files.probeContentType(file);
    if (type == null
        || !type.matches("image/(png|jpeg|gif|webp)|application/pdf|video/mp4|audio/mpeg"))
      type = "application/octet-stream";
    return ResponseEntity.ok()
        .header("Content-Security-Policy", "sandbox; default-src 'none'")
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(type))
        .body(new FileSystemResource(file));
  }
}
