package com.bbh.itss.makerchat.servicekdb.service;

import com.bbh.itss.makerchat.servicekdb.domain.KdbResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.pool2.impl.GenericObjectPool;
import org.springframework.stereotype.Service;
import com.kx.c;

import java.io.IOException;
import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class KdbService {

    private final GenericObjectPool<c> pool;

    private static final String PLAIN_NUMBER_WITH_UP_TO_TEN_DECIMALS = "0.##########";
    private static final ThreadLocal<DecimalFormat> DECIMAL_FORMAT_PER_THREAD = ThreadLocal.withInitial(
            () -> new DecimalFormat(PLAIN_NUMBER_WITH_UP_TO_TEN_DECIMALS, DecimalFormatSymbols.getInstance(Locale.ROOT)));

    private static class NonTableResultException extends RuntimeException {
        NonTableResultException(String message) {
            super(message);
        }
    }

    public KdbResponse query(String sql) {
        c conn = null;
        boolean discardConnection = false;
        try {
            String kdbSql = toKdbCall(sql);
            conn = pool.borrowObject();
            log.info("kdb sql: {}", kdbSql);

            Object result = conn.k(kdbSql);
            if (!(result instanceof c.Flip)) {
                throw new NonTableResultException("KDB returned an unexpected result type: "
                        + (result == null ? "null" : result.getClass().getSimpleName()));
            }
            c.Flip flip = (c.Flip) result;

            List<String> columns = flip.x != null ? Arrays.asList(flip.x) : List.of();
            List<Map<String, String>> rows = mapFlipToListOfMaps(flip);
            return KdbResponse.builder()
                    .dataTable(rows)
                    .rowCount(rows.size())
                    .columns(columns)
                    .executedKdbSql(kdbSql)
                    .executedSql(sql)
                    .build();
        } catch (c.KException | NonTableResultException e) {
            log.error("kdb query within kdb service failed [sql={}]", sql, e);
            throw new RuntimeException("Request Error KDB: " + e.getMessage(), e);
        } catch (IOException e) {
            log.error("kdb query within kdb service failed [sql={}]", sql, e);
            discardConnection = true;
            throw new RuntimeException("Request Error KDB: " + e.getMessage(), e);
        } catch (Exception e) {
            log.error("kdb query within kdb service failed [sql={}]", sql, e);
            discardConnection = true;
            throw new RuntimeException("Connection Pools Error: " + e.getMessage(), e);
        } finally {
            if (conn != null) {
                try {
                    if (discardConnection) {
                        pool.invalidateObject(conn);
                    } else {
                        pool.returnObject(conn);
                    }
                } catch (Exception e) {
                    log.error("Error while returning/invalidating connection", e);
                }
            }
        }
    }

    public static String toKdbCall(String sql) {
        return ".s.e[\"" + escapeForKdbString(sql) + "\"]";
    }

    static String escapeForKdbString(String sql) {
        if (sql == null) {
            return "";
        }
        return sql.trim()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replaceAll("[\\r\\n\\t]+", " ");
    }

    public List<Map<String, String>> mapFlipToListOfMaps(c.Flip flip) {
        List<Map<String, String>> resultList = new ArrayList<>();
        String[] columnNames = flip.x;
        Object[] columnData = flip.y;
        if (columnNames == null || columnNames.length == 0) {
            return resultList;
        }
        int rowCount = Array.getLength(columnData[0]);
        for (int i = 0; i < rowCount; i++) {
            Map<String, String> rowMap = new LinkedHashMap<>();
            for (int col = 0; col < columnNames.length; col++) {
                String colName = columnNames[col];
                Object colArray = columnData[col];
                Object rawValue = Array.get(colArray, i);
                rowMap.put(colName, convertValueToString(rawValue));
            }
            resultList.add(rowMap);
        }
        return resultList;
    }

    private String convertValueToString(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof char[]) {
            return new String((char[]) value);
        }
        if (value instanceof Double || value instanceof Float) {
            double dValue = ((Number) value).doubleValue();
            if (Double.isNaN(dValue) || Double.isInfinite(dValue)) {
                return "0";
            }
            return new BigDecimal(DECIMAL_FORMAT_PER_THREAD.get().format(dValue)).toPlainString();
        }
        return value.toString().trim();
    }
}
