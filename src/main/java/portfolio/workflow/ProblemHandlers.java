package portfolio.workflow;

import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class ProblemHandlers {
    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail workflow(ResponseStatusException error) {
        return ProblemDetail.forStatusAndDetail(error.getStatusCode(), error.getReason());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail invalid() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Input is invalid");
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail databaseFailure() {
        // Never disclose SQL, connection data or submitted values in error responses.
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Request could not be committed; check status before retrying");
    }
}
