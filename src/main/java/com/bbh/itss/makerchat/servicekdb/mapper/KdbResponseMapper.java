package com.bbh.itss.makerchat.servicekdb.mapper;

import com.bbh.itss.makerchat.servicekdb.api.dto.KdbResponseDto;
import com.bbh.itss.makerchat.servicekdb.domain.KdbResponse;
import org.springframework.stereotype.Component;


@Component
public class KdbResponseMapper {

    public KdbResponseDto toKdbResponseDto(KdbResponse kdbResponse) {
        return KdbResponseDto.builder()
                .dataTable(kdbResponse.getDataTable())
                .kdbSql(kdbResponse.getExecutedKdbSql())
                .executedSql(kdbResponse.getExecutedSql())
                .build();
    }
}
