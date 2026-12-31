package com.brasil57.api.controller;

import com.brasil57.infrastructure.providers.ExternalProviderException;
import com.brasil57.infrastructure.providers.InvalidProviderResponseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    public static ResponseEntity<ProblemDetail> validationProblem(Map<String, List<String>> errors) {
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        pd.setTitle("One or more validation errors occurred.");
        pd.setProperty("errors", errors);
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(pd);
    }

    public static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(pd);
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<ProblemDetail> handleBadRequest(Exception ex) {
        return problem(HttpStatus.BAD_REQUEST, "Parâmetros da requisição inválidos.");
    }

    @ExceptionHandler(ExternalProviderException.class)
    public ResponseEntity<ProblemDetail> handleExternalProvider(ExternalProviderException ex) {
        String msg = ex.isTimeout() ? "Tempo de cotação excedido." : "Serviço externo indisponível.";
        return problem(HttpStatus.SERVICE_UNAVAILABLE, msg);
    }

    @ExceptionHandler(InvalidProviderResponseException.class)
    public ResponseEntity<ProblemDetail> handleInvalidProviderResponse(InvalidProviderResponseException ex) {
        return problem(HttpStatus.BAD_GATEWAY, ex.getMessage());
    }
}
