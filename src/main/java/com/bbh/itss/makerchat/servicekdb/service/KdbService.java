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

    // DecimalFormat is NOT thread safe, so every thread gets its own instance (Locale.ROOT => always '.' decimal separator)
    private static final ThreadLocal<DecimalFormat> DECIMAL_FORMAT =
            ThreadLocal.withInitial(() -> new DecimalFormat("0.##########", DecimalFormatSymbols.getInstance(Locale.ROOT)));

    /** KDB answered with something that is not a table (e.g. an atom, a dictionary or an error string). */
    private static class UnexpectedResultException extends RuntimeException {
        UnexpectedResultException(String message) {
            super(message);
        }
    }

    public KdbResponse query(String sql) {
        c conn = null;
        boolean invalidate = false;
        try {
            String kdbSql = toKdbCall(sql);
            conn = pool.borrowObject();
            log.info("kdb sql: {}", kdbSql);

            Object result = conn.k(kdbSql);
            if (!(result instanceof c.Flip)) {
                throw new UnexpectedResultException("KDB returned an unexpected result type: "
                        + (result == null ? "null" : result.getClass().getSimpleName()));
            }
            c.Flip flip = (c.Flip) result;

            List<String> columns = flip.x != null ? Arrays.asList(flip.x) : List.of();
            return KdbResponse.builder()
                    .dataTable(mapFlipToListOfMaps(flip))
                    .columns(columns)
                    .executedKdbSql(kdbSql)
                    .executedSql(sql)
                    .build();
        } catch (c.KException e) {
            // KDB executed the call and answered with a q error (bad SQL / unknown column...).
            // The connection itself is healthy, so it goes back to the pool instead of being destroyed.
            log.error("kdb query within kdb service failed [sql={}]", sql, e);
            throw new RuntimeException("Request Error KDB: " + e.getMessage(), e);
        } catch (UnexpectedResultException e) {
            log.error("kdb query within kdb service returned unexpected result [sql={}]", sql, e);
            throw new RuntimeException("Request Error KDB: " + e.getMessage(), e);
        } catch (IOException e) {
            // the socket is broken: throw the connection away
            log.error("kdb query within kdb service failed [sql={}]", sql, e);
            invalidate = true;
            throw new RuntimeException("Request Error KDB: " + e.getMessage(), e);
        } catch (Exception e) {
            log.error("kdb query within kdb service failed [sql={}]", sql, e);
            invalidate = true;
            throw new RuntimeException("Connection Pools Error: " + e.getMessage(), e);
        } finally {
            if (conn != null) {
                try {
                    if (invalidate) {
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

    /**
     * Builds the q call that is sent to KDB: .s.e["<escaped sql>"].
     * Public/static so the controller can also report it when the query fails.
     */
    public static String toKdbCall(String sql) {
        return ".s.e[\"" + escapeForKdbString(sql) + "\"]";
    }

    /**
     * The SQL is embedded into a q string literal (.s.e["..."]), so backslashes
     * and double quotes must be escaped and line breaks flattened, otherwise
     * the q string is malformed before the SQL engine even sees it.
     */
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
            return new BigDecimal(DECIMAL_FORMAT.get().format(dValue)).toPlainString();
        }
        return value.toString().trim();
    }
}
