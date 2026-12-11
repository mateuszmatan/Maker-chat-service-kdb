package com.bbh.itss.makerchat.servicekdb.domain;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Result of one SQL query executed in KDB (the KDB stage of a chat request)")
public class KdbResponse {
    @Schema(description = "Result rows, column name -> value as text")
    private List<Map<String, String>> dataTable;
    @Schema(description = "Column names in the order returned by KDB")
    private List<String> columns;
    @Schema(description = "The q call that was sent to KDB")
    private String executedKdbSql;
    @Schema(description = "The SQL received from the caller")
    private String executedSql;
    @Schema(description = "Error description, set only when the query failed")
    private String error;
    @Schema(description = "X-Request-Id of the caller, or a generated id when the header is missing")
    private String traceId;
    @Schema(description = "Time spent by this service on the query (pool wait + KDB), in milliseconds")
    private Long durationMs;
    @Schema(description = "Number of rows in dataTable")
    private Integer rowCount;
}
