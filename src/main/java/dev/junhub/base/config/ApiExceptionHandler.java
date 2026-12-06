package dev.junhub.base.config;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.util.List;
import java.util.Map;

/**
 * Turn validation failures into a 400 with a machine-readable body instead of Spring's default 500.
 * Three different exceptions all mean "the client sent a bad shape":
 *   - MethodArgumentNotValidException  — @Valid on a @RequestBody object
 *   - HandlerMethodValidationException — @Valid on a non-body method parameter (Spring 6.1+)
 *   - ConstraintViolationException     — @Validated on the controller class → AOP method validation (our List<@Valid Dto>)
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    public record FieldError(String field, String message) {}

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<?> handleMethodValidation(HandlerMethodValidationException ex) {
        List<FieldError> errors = ex.getAllErrors().stream()
                .map(e -> new FieldError(code(e), e.getDefaultMessage()))
                .toList();
        return body(errors);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleBodyValidation(MethodArgumentNotValidException ex) {
        List<FieldError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldError(e.getField(), e.getDefaultMessage()))
                .toList();
        return body(errors);
    }

    @ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
    public ResponseEntity<?> handleConstraintViolation(jakarta.validation.ConstraintViolationException ex) {
        // @Validated on the controller class → method-parameter validation goes through AOP and raises this, not
        // HandlerMethodValidationException. The property path looks like "putStaff.input[0].maxHoursPerWeek".
        List<FieldError> errors = ex.getConstraintViolations().stream()
                .map(v -> new FieldError(String.valueOf(v.getPropertyPath()), v.getMessage()))
                .toList();
        return body(errors);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", "validation", "errors", List.of(new FieldError("request", ex.getMessage()))));
    }

    @ExceptionHandler(jakarta.persistence.EntityNotFoundException.class)
    public ResponseEntity<?> handleNotFound(jakarta.persistence.EntityNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "not_found", "message", ex.getMessage()));
    }

    private static ResponseEntity<?> body(List<FieldError> errors) {
        return ResponseEntity.badRequest().body(Map.of("error", "validation", "errors", errors));
    }

    private static String code(Object e) {
        // HandlerMethodValidationException's MessageSourceArguments carry the parameter path; fall back to the class name.
        try {
            return e instanceof org.springframework.context.MessageSourceResolvable r && r.getArguments() != null && r.getArguments().length > 0
                    ? String.valueOf(r.getArguments()[0]) : "payload";
        } catch (Exception ignored) {
            return "payload";
        }
    }
}
