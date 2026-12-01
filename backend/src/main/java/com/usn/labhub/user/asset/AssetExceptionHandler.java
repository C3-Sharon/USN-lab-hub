package com.usn.labhub.user.asset;

import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.controller.AssetController;
import com.usn.labhub.user.controller.AssetLoanController;
import com.usn.labhub.user.controller.AssetMaintenanceController;
import com.usn.labhub.user.controller.AssetMediaController;
import com.usn.labhub.user.controller.ComponentMediaController;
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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {
        AssetController.class, AssetLoanController.class, AssetMaintenanceController.class,
        AssetMediaController.class, ComponentMediaController.class})
public class AssetExceptionHandler {
    @ExceptionHandler(AssetApiException.class)
    public ResponseEntity<Result<Object>> handle(AssetApiException exception) {
        Result<Object> result = Result.error(exception.getStatus().value(), exception.getMessage(),
                exception.getReason());
        Map<String, Object> data = new LinkedHashMap<>();
        if (exception.getData() != null) {
            data.putAll(exception.getData());
        }
        data.put("traceId", UUID.randomUUID().toString());
        result.setData(data);
        return ResponseEntity.status(exception.getStatus()).body(result);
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
