# API Reference

| | |
|---|---|
| **Document** | API reference |
| **Service** | `maker-chat-service-kdb` |
| **Applies to** | Version 1.0.0 |
| **Last updated** | 11 December 2026 |

## 1. Overview

Maker-chat Service KDB offers one operation: it executes a SQL statement in KDB and returns the result. The operation is called by the Maker-chat application backend after the AI service has translated a user's question into SQL.

| Item | Value |
|---|---|
| Base path | `/api/kdb` |
| Default port | `8082` |
| Authentication | None. Access is restricted at network level, see the [installation and deployment guide](SETUP.md). |
| Response format | JSON (`application/json`) |
| Machine-readable description | OpenAPI 3.1, see section 8 |

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/kdb/query` | Execute one SQL statement in KDB |

## 2. Execute a statement

### 2.1 Request

`POST /api/kdb/query`

| Header | Required | Description |
|---|---|---|
| `Content-Type` | Recommended | `text/plain`. The body is always read as text, whatever type is declared, with one exception: `application/x-www-form-urlencoded` must not be used, because the statement would then arrive URL-encoded. |
| `X-Request-Id` | Optional | Identifier of the caller's request, for example the identifier of its audit event. It is returned as `traceId` and written to the log. Allowed: 1 to 64 characters from letters, digits, underscore, dot and hyphen. A missing value, or one that does not meet this rule, is replaced by a generated UUID. |

The request body is the SQL statement itself. It is not wrapped in JSON and not enclosed in quotation marks. It is read as UTF-8 unless the `Content-Type` header names another character set.

```bash
curl -X POST http://localhost:8082/api/kdb/query \
  -H 'Content-Type: text/plain' \
  -H 'X-Request-Id: evt-1001' \
  --data-binary "SELECT date, sym, SUM(volume) AS volume FROM trades WHERE date = DATE '2026-01-30' GROUP BY date, sym"
```

### 2.2 Processing

1. The service removes leading and trailing blanks from the statement, replaces line breaks and tabs by single blanks and escapes backslashes and quotation marks.
2. It embeds the statement into a call of the KDB SQL interface: `.s.e["<statement>"]`.
3. It takes a connection from its pool, sends the call and waits for the answer.
4. It converts the returned table into rows of text values, see section 5.

The service does not analyse or restrict the statement. Checks such as "read-only statements only" belong to the caller.

### 2.3 Response

The response has the same structure for success and for failure.

| Field | Type | On success | On failure | Description |
|---|---|---|---|---|
| `dataTable` | array of objects | rows | `null` | One object per row. Keys are the column names, in the order of the table; values are text. |
| `columns` | array of strings | column names | `null` | Column names in the order returned by KDB |
| `rowCount` | integer | number of rows | `null` | Number of entries in `dataTable` |
| `executedSql` | string | set | set | The statement as received |
| `executedKdbSql` | string | set | set | The call that was sent to KDB |
| `error` | string | `null` | set | Reason of the failure, see section 4 |
| `traceId` | string | set | set | Value of `X-Request-Id`, or the generated UUID |
| `durationMs` | integer | set | set | Time the service spent on the request, in milliseconds: waiting for a connection, the KDB call and the conversion of the result. Network time between caller and service is not included. |

Example of a successful response, HTTP 200:

```json
{
  "dataTable": [
    { "date": "2026-01-30", "sym": "EURUSD", "volume": "1250000.5" },
    { "date": "2026-01-30", "sym": "USDJPY", "volume": "730000" }
  ],
  "columns": ["date", "sym", "volume"],
  "executedKdbSql": ".s.e[\"SELECT date, sym, SUM(volume) AS volume FROM trades WHERE date = DATE '2026-01-30' GROUP BY date, sym\"]",
  "executedSql": "SELECT date, sym, SUM(volume) AS volume FROM trades WHERE date = DATE '2026-01-30' GROUP BY date, sym",
  "error": null,
  "traceId": "evt-1001",
  "durationMs": 18,
  "rowCount": 2
}
```

A statement that selects no rows is a success: `dataTable` is an empty array and `rowCount` is `0`.

Example of a failed request, HTTP 500:

```json
{
  "dataTable": null,
  "columns": null,
  "executedKdbSql": ".s.e[\"SELECT * FROM missing_table\"]",
  "executedSql": "SELECT * FROM missing_table",
  "error": "kdb error [traceId=evt-1002]: Request Error KDB: missing_table",
  "traceId": "evt-1002",
  "durationMs": 8,
  "rowCount": null
}
```

## 3. Status codes

| Status | Meaning | Body |
|---|---|---|
| `200 OK` | KDB executed the statement and returned a table | Response of section 2.3 |
| `400 Bad Request` | The request has no body | Standard error body of the framework |
| `405 Method Not Allowed` | A method other than `POST` was used | Standard error body of the framework |
| `500 Internal Server Error` | The statement could not be executed. This includes statements that KDB rejects, such as a reference to an unknown table. | Response of section 2.3 with `error` set |

## 4. Errors

The field `error` has the form `kdb error [traceId=<traceId>]: <reason>`.

| Reason | Meaning | Connection |
|---|---|---|
| `Request Error KDB: <message of KDB>` | KDB executed the call and answered with an error, typically the name of an unknown table or column, or a short KDB error code | Kept in the pool |
| `Request Error KDB: KDB returned an unexpected result type: <type>` | The statement did not produce a table | Kept in the pool |
| `Request Error KDB: access` | KDB rejected the account of the service | None was opened |
| `Request Error KDB: <network message>` | KDB could not be reached, or the connection broke during the call, for example `Connection refused` | Discarded |
| `Connection Pools Error: <message>` | No connection became available, for example `Timeout waiting for idle object` after 30 seconds with all connections busy | None was obtained |

## 5. Values

All values in `dataTable` are text. The caller converts them where it needs numbers or dates.

| KDB type | Text in the response | Example |
|---|---|---|
| symbol | The text, without leading and trailing blanks | `EURUSD` |
| string | The text as stored | `New York` |
| boolean | `true` or `false` | `true` |
| short, int, long | Decimal digits | `1234567` |
| real, float | Plain decimal notation without exponent, at most 10 decimal places, without trailing zeros | `1234.5`, `2000000`, `0.3333333333` |
| date | `yyyy-MM-dd` | `2026-01-30` |
| time | ISO 8601 time | `09:30:15` |
| timestamp | ISO 8601 instant in UTC | `2026-01-30T09:30:15Z` |
| empty item of a mixed list | Empty text | |

### 5.1 Known limitations

- A KDB null of type real or float, and an infinite value, is returned as `0`. It cannot be told apart from a real zero.
- A KDB null of an integer or temporal type is returned as the placeholder value of the KX driver, for example `-9223372036854775808` for a null long and `-999999999-01-01` for a null date.
- Text is exchanged with KDB in the character set ISO 8859-1, the default of the KX driver. A character outside that set is replaced by a question mark.

## 6. Tracing and audit

The service is one stage of a request that starts in the Maker-chat GUI. To connect the stages:

1. The caller sends the identifier of its audit event in `X-Request-Id`.
2. The service returns it as `traceId`, on success and on failure, together with `durationMs` and `rowCount`.
3. The service writes the same identifier to its log, so that a request can be followed from the audit log of the application to the log of this service.

`durationMs`, `rowCount`, `executedSql`, `executedKdbSql` and, on failure, `error` are the result of the KDB stage that the application can store and display.

## 7. Compatibility

The fields `dataTable`, `columns`, `executedSql`, `executedKdbSql` and `error` keep their names and meaning. `traceId`, `durationMs` and `rowCount` were added in December 2026. Future versions may add fields; they do not rename or remove existing ones. Callers must ignore fields they do not know.

## 8. OpenAPI and Swagger UI

| Resource | Path |
|---|---|
| Swagger UI | `/swagger-ui.html` |
| OpenAPI document, JSON | `/v3/api-docs` |
| OpenAPI document, YAML | `/v3/api-docs.yaml` |

The OpenAPI document is generated from the code at run time and is therefore always in line with the deployed version. Both resources can be switched off, see the [installation and deployment guide](SETUP.md).

## 9. Convention for data services

Maker-chat uses one data service per database. This service sets the convention intended for all of them, so that the application backend can treat every data service alike:

| Aspect | Convention |
|---|---|
| Operation | `POST /api/<database>/query`, for example `/api/kdb/query` |
| Request | The SQL statement as the body, `X-Request-Id` as an optional header |
| Response | The structure of section 2.3, for success and for failure |
| Status codes | `200` for an executed statement, `500` with `error` set for a failure |
| Description | OpenAPI document under `/v3/api-docs` |
