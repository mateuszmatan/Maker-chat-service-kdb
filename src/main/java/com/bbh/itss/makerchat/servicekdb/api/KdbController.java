package com.bbh.itss.makerchat.servicekdb.api;

import java.util.UUID;

import com.bbh.itss.makerchat.servicekdb.domain.KdbResponse;
import com.bbh.itss.makerchat.servicekdb.mapper.KdbResponseMapper;
import com.bbh.itss.makerchat.servicekdb.service.KdbService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kdb")
public class KdbController {

    private final KdbService kdbService;
    private final KdbResponseMapper kdbResponseMapper;

    @PostMapping("/query")
    public ResponseEntity<KdbResponse> query(@RequestBody String sql) {

        try {
            return ResponseEntity.ok(kdbService.query(sql));
        } catch (Exception e) {
            String traceId = UUID.randomUUID().toString();
            log.error("kdb query failed [traceId={}] sql={}", traceId, sql, e);
            String reason = (e.getMessage() == null || e.getMessage().isBlank())
                    ? e.getClass().getSimpleName()
                    : e.getMessage();
            // Return the SQL, the q call and the real KDB message so callers can display / debug them
            return ResponseEntity.internalServerError()
                    .body(KdbResponse.builder()
                            .error("kdb error [traceId=" + traceId + "]: " + reason)
                            .executedSql(sql)
                            .executedKdbSql(KdbService.toKdbCall(sql))
                            .build());
        }
    }
}
