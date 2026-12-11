package com.bbh.itss.makerchat.servicekdb.regression

import com.bbh.itss.makerchat.servicekdb.domain.KdbResponse
import com.bbh.itss.makerchat.servicekdb.service.KdbService
import com.fasterxml.jackson.databind.ObjectMapper
import com.kx.c
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * Pins the behaviour other services depend on: how SQL is embedded into the q call,
 * how KDB values are rendered as text and what the JSON of a response looks like.
 * A change that breaks one of these cases changes what users see in the GUI.
 */
class KdbContractRegressionSpec extends Specification {

    KdbService service = new KdbService(null)

    @Unroll
    def "SQL #description is embedded into the q call as #call"() {
        expect:
        KdbService.toKdbCall(sql) == call

        where:
        description                 | sql                                   || call
        'plain'                     | 'select * from t'                     || '.s.e["select * from t"]'
        'with surrounding blanks'   | '  select 1 \n'                       || '.s.e["select 1"]'
        'with double quotes'        | 'select "a b" from t'                 || '.s.e["select \\"a b\\" from t"]'
        'with a backslash'          | "select 'a\\b' from t"                || ".s.e[\"select 'a\\\\b' from t\"]"
        'that tries to end the q string' | 'select 1"];system"ls'           || '.s.e["select 1\\"];system\\"ls"]'
        'on several lines'          | 'select a,\r\n\tb\nfrom t'            || '.s.e["select a, b from t"]'
        "with single quotes"        | "select * from t where c = 'A & B'"   || ".s.e[\"select * from t where c = 'A & B'\"]"
        'missing'                   | null                                  || '.s.e[""]'
    }

    @Unroll
    def "a KDB #description is shown as '#text'"() {
        when:
        def rows = service.mapFlipToListOfMaps(new c.Flip(['v'] as String[], [column] as Object[]))

        then:
        rows == [[v: text]]

        where:
        description                  | column                                   || text
        'symbol'                     | ['EURUSD'] as String[]                   || 'EURUSD'
        'padded symbol'              | [' BARROW HANLEY '] as String[]          || 'BARROW HANLEY'
        'string (char list)'         | ['New York'.toCharArray()] as Object[]   || 'New York'
        'long'                       | [3062254L] as long[]                     || '3062254'
        'int'                        | [7] as int[]                             || '7'
        'boolean'                    | [true] as boolean[]                      || 'true'
        'float'                      | [1234.5d] as double[]                    || '1234.5'
        'whole float'                | [2000000d] as double[]                   || '2000000'
        'large float'                | [1.23e15d] as double[]                   || '1230000000000000'
        'float with binary noise'    | [0.1d + 0.2d] as double[]                || '0.3'
        'float beyond 10 decimals'   | [1 / 3d] as double[]                     || '0.3333333333'
        'tiny negative float'        | [-1e-12d] as double[]                    || '0'
        'real'                       | [2.5f] as float[]                        || '2.5'
        'null float'                 | [Double.NaN] as double[]                 || '0'
        'infinite float'             | [Double.POSITIVE_INFINITY] as double[]   || '0'
        'date'                       | [LocalDate.of(2026, 1, 30)] as LocalDate[] || '2026-01-30'
        'time'                       | [LocalTime.of(9, 30, 15)] as LocalTime[] || '09:30:15'
        'timestamp'                  | [Instant.parse('2026-01-30T09:30:15Z')] as Instant[] || '2026-01-30T09:30:15Z'
        'missing value in a list'    | [null] as Object[]                       || ''
    }

    def "rows keep the column order of the table"() {
        given:
        def flip = new c.Flip(['date', 'sym', 'volumeUSD'] as String[],
                [[LocalDate.of(2026, 1, 30), LocalDate.of(2026, 1, 31)] as LocalDate[],
                 ['EURUSD', 'USDJPY'] as String[],
                 [10.25d, 20d] as double[]] as Object[])

        when:
        def rows = service.mapFlipToListOfMaps(flip)

        then:
        rows*.keySet()*.toList() == [['date', 'sym', 'volumeUSD']] * 2
        rows == [[date: '2026-01-30', sym: 'EURUSD', volumeUSD: '10.25'],
                 [date: '2026-01-31', sym: 'USDJPY', volumeUSD: '20']]
    }

    def "the response JSON keeps the fields the GUI backend reads"() {
        given:
        def mapper = new ObjectMapper()
        def response = KdbResponse.builder().dataTable([[a: '1']]).columns(['a']).executedSql('select 1')
                .executedKdbSql('.s.e["select 1"]').error('boom').traceId('req-1').durationMs(12L).rowCount(1).build()

        expect:
        mapper.readValue(mapper.writeValueAsString(response), Map) == [
                dataTable     : [[a: '1']],
                columns       : ['a'],
                executedKdbSql: '.s.e["select 1"]',
                executedSql   : 'select 1',
                error         : 'boom',
                traceId       : 'req-1',
                durationMs    : 12,
                rowCount      : 1]
    }

    def "a response written before traceId, durationMs and rowCount existed can still be read"() {
        when:
        def response = new ObjectMapper().readValue(
                '{"dataTable":[{"a":"1"}],"columns":["a"],"executedKdbSql":"q","executedSql":"s","error":null}', KdbResponse)

        then:
        response == KdbResponse.builder().dataTable([[a: '1']]).columns(['a']).executedKdbSql('q').executedSql('s').build()
    }
}
