package com.bbh.itss.makerchat.servicekdb.service

import com.kx.c
import org.apache.commons.pool2.impl.GenericObjectPool
import spock.lang.Specification
import spock.lang.Unroll

class KdbServiceSpec extends Specification {

    GenericObjectPool<c> pool = Mock()
    c conn = Mock()
    KdbService service = new KdbService(pool)

    static c.Flip table(Map<String, Object> columns) {
        new c.Flip(columns.keySet() as String[], columns.values() as Object[])
    }

    static c.KException kdbError(String message) {
        def ctor = c.KException.getDeclaredConstructor(String)
        ctor.accessible = true
        ctor.newInstance(message)
    }

    def "returns the KDB table as rows and gives the connection back to the pool"() {
        given:
        def sql = 'select sym, volumeUSD from volReportKDB'

        when:
        def response = service.query(sql)

        then:
        1 * pool.borrowObject() >> conn
        1 * conn.k('.s.e["select sym, volumeUSD from volReportKDB"]') >>
                table(sym: ['EURUSD', 'USDJPY'] as String[], volumeUSD: [1.5d, 2000000d] as double[])
        1 * pool.returnObject(conn)
        0 * pool.invalidateObject(_)

        response.dataTable == [[sym: 'EURUSD', volumeUSD: '1.5'], [sym: 'USDJPY', volumeUSD: '2000000']]
        response.columns == ['sym', 'volumeUSD']
        response.rowCount == 2
        response.executedSql == sql
        response.executedKdbSql == '.s.e["select sym, volumeUSD from volReportKDB"]'
        response.error == null
    }

    def "an empty result is an empty table, not an error"() {
        when:
        def response = service.query('select 1')

        then:
        1 * pool.borrowObject() >> conn
        1 * conn.k(_ as String) >> flip
        response.dataTable == []
        response.rowCount == 0
        response.columns == columns

        where:
        flip                                    | columns
        table(sym: [] as String[])              | ['sym']
        new c.Flip([] as String[], [] as Object[]) | []
        new c.Flip(null as String[], null)      | []
    }

    def "a q error keeps the healthy connection in the pool"() {
        when:
        service.query('select nope from volReportKDB')

        then:
        1 * pool.borrowObject() >> conn
        1 * conn.k(_ as String) >> { throw kdbError('nope') }
        1 * pool.returnObject(conn)
        0 * pool.invalidateObject(_)
        def e = thrown(RuntimeException)
        e.message == 'Request Error KDB: nope'
    }

    @Unroll
    def "a non-table answer (#description) is reported and the connection is kept"() {
        when:
        service.query('select 1')

        then:
        1 * pool.borrowObject() >> conn
        1 * conn.k(_ as String) >> answer
        1 * pool.returnObject(conn)
        0 * pool.invalidateObject(_)
        def e = thrown(RuntimeException)
        e.message == "Request Error KDB: KDB returned an unexpected result type: $type"

        where:
        description  | answer                                         || type
        'atom'       | 42L                                            || 'Long'
        'dictionary' | new c.Dict(['a'] as String[], [1] as int[])    || 'Dict'
        'nothing'    | null                                           || 'null'
    }

    def "a broken socket throws the connection away"() {
        when:
        service.query('select 1')

        then:
        1 * pool.borrowObject() >> conn
        1 * conn.k(_ as String) >> { throw new IOException('Connection reset') }
        1 * pool.invalidateObject(conn)
        0 * pool.returnObject(_)
        def e = thrown(RuntimeException)
        e.message == 'Request Error KDB: Connection reset'
    }

    def "no free connection is reported as a pool error"() {
        when:
        service.query('select 1')

        then:
        1 * pool.borrowObject() >> { throw new NoSuchElementException('Timeout waiting for idle object') }
        0 * pool.returnObject(_)
        0 * pool.invalidateObject(_)
        def e = thrown(RuntimeException)
        e.message == 'Connection Pools Error: Timeout waiting for idle object'
    }

    def "a failure while returning the connection does not lose the result"() {
        when:
        def response = service.query('select 1')

        then:
        1 * pool.borrowObject() >> conn
        1 * conn.k(_ as String) >> table(a: [1] as int[])
        1 * pool.returnObject(conn) >> { throw new IllegalStateException('pool closed') }
        response.dataTable == [[a: '1']]
    }
}
