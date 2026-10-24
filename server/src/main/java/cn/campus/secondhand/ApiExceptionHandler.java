package cn.campus.secondhand;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;
import java.util.UUID;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> rejected(ResponseStatusException error, HttpServletRequest request, HttpServletResponse response) {
        int status = error.getStatusCode().value();
        String message = error.getReason();
        if (message == null || message.isBlank()) message = switch (status) {
            case 401 -> "请登录后重试";
            case 403 -> "当前账户无权执行该操作";
            case 404 -> "记录不存在或无权访问";
            default -> "请求参数或当前业务状态不允许此操作";
        };
        return failure(status, status * 100, message, request, response);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, MethodArgumentNotValidException.class})
    ResponseEntity<?> invalid(Exception error, HttpServletRequest request, HttpServletResponse response) {
        return failure(400, 40000, "请求格式或参数无效，请检查后重试", request, response);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<?> method(Exception error, HttpServletRequest request, HttpServletResponse response) {
        return failure(405, 40500, "该接口不支持此请求方式", request, response);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<?> missing(Exception error, HttpServletRequest request, HttpServletResponse response) {
        return failure(404, 40400, "接口或资源不存在", request, response);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<?> tooLarge(Exception error, HttpServletRequest request, HttpServletResponse response) {
        return failure(413, 41300, "上传文件超过大小限制", request, response);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate(Exception error, HttpServletRequest request, HttpServletResponse response) {
        return failure(409, 40901, "记录已存在，请刷新并确认操作结果", request, response);
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    ResponseEntity<?> concurrent(Exception error, HttpServletRequest request, HttpServletResponse response) {
        return failure(409, 40902, "操作发生并发冲突，请刷新并确认结果后重试", request, response);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unexpected(Exception error, HttpServletRequest request, HttpServletResponse response) {
        ResponseEntity<?> result = failure(500, 50000, "服务暂时无法完成请求，请凭追踪 ID 联系管理员", request, response);
        log.error("API request failed, traceId={}", response.getHeader("X-Trace-Id"), error);
        return result;
    }

    private ResponseEntity<?> failure(int status, int code, String message, HttpServletRequest request,
                                      HttpServletResponse response) {
        String trace = response.getHeader("X-Trace-Id");
        if (trace == null || trace.isBlank()) {
            Object existing = request.getAttribute("market.orderTraceId");
            trace = existing instanceof String value ? value : UUID.randomUUID().toString();
        }
        response.setHeader("X-Trace-Id", trace);
        response.setHeader("Cache-Control", "no-store");
        return ResponseEntity.status(status).body(Map.of("code", code, "message", message, "traceId", trace));
    }
}
