package com.bbh.itss.makerchat.servicekdb.api;

import com.bbh.itss.makerchat.servicekdb.domain.KdbResponse;
import com.bbh.itss.makerchat.servicekdb.service.KdbService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kdb")
@Tag(name = "KDB", description = "Executes SQL generated for the KDB domain")
public class KdbController {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final String SAFE_REQUEST_ID = "[\\w.-]{1,64}";

    private final KdbService kdbService;

    @PostMapping(value = "/query", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Run a SQL query in KDB", description = "The body is the raw SQL text (not a JSON string). "
            + "Errors come back as the same JSON with 'error' set, so callers can show the SQL and the KDB message.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "SQL to execute", required = true,
            content = @Content(mediaType = "text/plain", schema = @Schema(type = "string"),
                    examples = @ExampleObject("SELECT date, SUM(volumeUSD) FROM volReportKDB WHERE date = DATE '2026-01-30' GROUP BY date")))
    @ApiResponse(responseCode = "200", description = "Query executed")
    @ApiResponse(responseCode = "500", description = "KDB rejected the query or is unreachable")
    public ResponseEntity<KdbResponse> query(
            @RequestBody String sql,
            @Parameter(description = "Caller's request id (audit event), echoed as traceId")
            @RequestHeader(value = REQUEST_ID_HEADER, required = false) String requestId) {
        // the id ends up in logs, so anything that is not a plain token is replaced
        String traceId = requestId != null && requestId.matches(SAFE_REQUEST_ID) ? requestId : UUID.randomUUID().toString();
        long start = System.nanoTime();
        try {
            KdbResponse response = kdbService.query(sql).toBuilder().traceId(traceId).durationMs(elapsedMs(start)).build();
            log.info("kdb query done [traceId={}] rows={} durationMs={}", traceId, response.getRowCount(), response.getDurationMs());
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("kdb query failed [traceId={}] sql={}", traceId, sql, e);
            String reason = (e.getMessage() == null || e.getMessage().isBlank()) ? e.getClass().getSimpleName() : e.getMessage();
            // Return the SQL, the q call and the real KDB message so callers can display / debug them
            return ResponseEntity.internalServerError().body(KdbResponse.builder()
                    .error("kdb error [traceId=" + traceId + "]: " + reason)
                    .executedSql(sql)
                    .executedKdbSql(KdbService.toKdbCall(sql))
                    .traceId(traceId)
                    .durationMs(elapsedMs(start))
                    .build());
        }
    }

    private static long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
