package com.usn.labhub.user.fabrication;

import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.controller.FabricationController;
import com.usn.labhub.user.hardware.HardwareApiException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;
import java.util.UUID;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = FabricationController.class)
public class FabricationExceptionHandler {

    @ExceptionHandler(FabricationApiException.class)
    public ResponseEntity<Result<Object>> handle(FabricationApiException exception) {
        return respond(exception.getStatus(), exception.getMessage(), exception.getReason());
    }

    @ExceptionHandler(HardwareApiException.class)
    public ResponseEntity<Result<Object>> handle(HardwareApiException exception) {
        return respond(exception.getStatus(), exception.getMessage(), exception.getReason());
    }

    private ResponseEntity<Result<Object>> respond(HttpStatus status, String message, String reason) {
        Result<Object> result = Result.error(status.value(), message, reason);
        result.setData(Map.of("traceId", UUID.randomUUID().toString()));
        return ResponseEntity.status(status).body(result);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class, MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class})
    public ResponseEntity<Result<Object>> invalid(Exception exception) {
        Result<Object> result = Result.error(400, "参数错误", "INVALID_PARAMETER");
        result.setData(Map.of("traceId", UUID.randomUUID().toString()));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(result);
    }
}
