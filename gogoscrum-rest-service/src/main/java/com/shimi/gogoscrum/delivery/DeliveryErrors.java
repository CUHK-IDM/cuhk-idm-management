package com.shimi.gogoscrum.delivery;

import java.util.Map;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class DeliveryErrors {
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    jakarta.persistence.OptimisticLockException.class,
    DuplicateKeyException.class
  })
  ResponseEntity<?> changed(Exception e) {
    return ResponseEntity.status(409)
        .body(
            Map.of(
                "code",
                "deliveryConflict",
                "message",
                e instanceof DuplicateKeyException ? "该记录已存在，请检查名称或编号" : "内容已变化，请保留草稿并刷新后核对"));
  }
}
