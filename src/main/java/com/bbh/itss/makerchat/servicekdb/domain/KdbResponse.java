package com.bbh.itss.makerchat.servicekdb.domain;


import lombok.*;

import java.util.List;
import java.util.Map;

@Builder
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class KdbResponse {
    private List<Map<String, String>> dataTable;
    private List<String> columns;
    private String executedKdbSql;
    private String executedSql;
    private String error;
}
