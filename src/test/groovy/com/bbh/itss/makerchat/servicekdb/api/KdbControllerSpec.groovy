package com.bbh.itss.makerchat.servicekdb.api

import com.bbh.itss.makerchat.servicekdb.domain.KdbResponse
import com.bbh.itss.makerchat.servicekdb.service.KdbService
import org.springframework.http.HttpStatus
import spock.lang.Specification
import spock.lang.Unroll

class KdbControllerSpec extends Specification {

    static final String UUID_PATTERN = /[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/

    KdbService service = Mock()
    KdbController controller = new KdbController(service)

    def "returns the table with the caller's request id and the time spent"() {
        given:
        def sql = 'select 1'

        when:
        def result = controller.query(sql, 'req-42')

        then:
        1 * service.query(sql) >> KdbResponse.builder().dataTable([[a: '1']]).columns(['a']).rowCount(1)
                .executedSql(sql).executedKdbSql('.s.e["select 1"]').build()
        result.statusCode == HttpStatus.OK
        with(result.body) {
            dataTable == [[a: '1']]
            columns == ['a']
            rowCount == 1
            executedSql == sql
            executedKdbSql == '.s.e["select 1"]'
            traceId == 'req-42'
            durationMs >= 0
            error == null
        }
    }

    @Unroll
    def "a request id that is #description is replaced by a generated one"() {
        when:
        def result = controller.query('select 1', requestId)

        then:
        1 * service.query(_) >> new KdbResponse()
        result.body.traceId ==~ UUID_PATTERN

        where:
        description        | requestId
        'missing'          | null
        'empty'            | ''
        'multi-line'       | 'abc\nERROR forged log line'
        'too long'         | 'x' * 65
        'not a plain token' | 'a b;c'
    }

    def "a failed query answers 500 with the SQL, the q call and the KDB message"() {
        given:
        def sql = 'select "x" from t'

        when:
        def result = controller.query(sql, 'req-7')

        then:
        1 * service.query(sql) >> { throw new RuntimeException('Request Error KDB: type') }
        result.statusCode == HttpStatus.INTERNAL_SERVER_ERROR
        with(result.body) {
            error == 'kdb error [traceId=req-7]: Request Error KDB: type'
            executedSql == sql
            executedKdbSql == '.s.e["select \\"x\\" from t"]'
            traceId == 'req-7'
            durationMs >= 0
            dataTable == null
            rowCount == null
        }
    }

    @Unroll
    def "an exception with #description message is reported by its type"() {
        when:
        def result = controller.query('select 1', 'req-8')

        then:
        1 * service.query(_) >> { throw new IllegalStateException(message as String) }
        result.body.error == 'kdb error [traceId=req-8]: IllegalStateException'

        where:
        description | message
        'no'        | null
        'a blank'   | '  '
    }
}
