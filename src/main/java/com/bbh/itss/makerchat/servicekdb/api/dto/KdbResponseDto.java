package com.bbh.itss.makerchat.servicekdb.api.dto;

import lombok.*;

import java.util.List;
import java.util.Map;

@Builder
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class KdbResponseDto {
    private List<Map<String, String>> dataTable;
    private String kdbSql;
    private String executedSql;
}
