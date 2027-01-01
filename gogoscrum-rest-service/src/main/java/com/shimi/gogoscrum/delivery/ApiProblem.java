package com.shimi.gogoscrum.delivery;

import com.shimi.gsf.core.exception.BaseServiceException;
import java.util.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

class ApiProblem extends RuntimeException {
  final int status;
  final String code, path;

  ApiProblem(int status, String code, String path, String message) {
    super(message);
    this.status = status;
    this.code = code;
    this.path = path;
  }

  Map<String, Object> body() {
    return Map.of(
        "requestId",
        UUID.randomUUID().toString(),
        "errors",
        List.of(Map.of("path", path, "code", code, "message", getMessage())));
  }
}

@RestControllerAdvice(assignableTypes = {DeveloperApi.class, BailianStartup.class, MeetingImportApi.class})
@Order(-100)
class DeveloperErrors {
  @ExceptionHandler(ApiProblem.class)
  ResponseEntity<?> api(ApiProblem e) {
    return ResponseEntity.status(e.status).body(e.body());
  }

  @ExceptionHandler(BaseServiceException.class)
  ResponseEntity<?> business(BaseServiceException e) {
    return api(
        new ApiProblem(
            e.getStatus() == null ? 422 : e.getStatus().value(),
            Objects.toString(e.getCode(), "RULE"),
            "",
            e.getMessage()));
  }

  @ExceptionHandler({
    IllegalArgumentException.class,
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.bind.MissingRequestHeaderException.class,
    org.springframework.web.bind.MissingServletRequestParameterException.class,
    java.time.DateTimeException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
  })
  ResponseEntity<?> invalid(Exception e) {
    return api(new ApiProblem(422, "INVALID_REQUEST", "", "请检查请求体、参数及 Idempotency-Key"));
  }
}

@RestControllerAdvice(assignableTypes={MilestoneApi.class,ProjectEventApi.class})
@Order(-100)
class ArchiveErrors {
  @ExceptionHandler(ApiProblem.class)
  ResponseEntity<?> archive(ApiProblem e) {
    return ResponseEntity.status(e.status).body(e.body());
  }
}
