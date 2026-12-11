package com.bbh.itss.makerchat.servicekdb.config

import com.bbh.itss.makerchat.servicekdb.support.FakeKdbServer
import com.kx.c
import spock.lang.Specification

import java.time.Duration

class KdbConfigSpec extends Specification {

    KdbConfigProperties properties = new KdbConfigProperties(host: 'localhost', port: 1, username: 'user', password: 'secret')

    def "the pool is small, validates on borrow and waits at most 30 seconds"() {
        when:
        def pool = new KdbConfig(properties).kdbPool()

        then:
        pool.maxTotal == 5
        pool.maxIdle == 2
        pool.minIdle == 1
        pool.testOnBorrow
        pool.maxWaitDuration == Duration.ofSeconds(30)
        pool.minEvictableIdleDuration == Duration.ofSeconds(30)

        cleanup:
        pool?.close()
    }

    def "a connection is validated with a trivial q call and closed when destroyed"() {
        given:
        def factory = new KdbConfig(properties).kdbPool().factory
        c healthy = Mock()
        c broken = Mock() { k('1+1') >> { throw new IOException('Broken pipe') } }

        expect:
        factory.validateObject(factory.wrap(healthy))
        !factory.validateObject(factory.wrap(broken))

        when:
        factory.destroyObject(factory.wrap(healthy))

        then:
        1 * healthy.close()
    }

    def "connections log in to the configured host with user:password"() {
        given:
        def server = new FakeKdbServer({ 0L })
        properties.port = server.port
        def pool = new KdbConfig(properties).kdbPool()

        when:
        def conn = pool.borrowObject()

        then:
        server.credentials == ['user:secret']
        server.queries == ['1+1']

        cleanup:
        conn && pool.returnObject(conn)
        pool?.close()
        server?.close()
    }

    def "a login rejected by KDB fails the borrow with the 'access' error"() {
        given:
        def server = new FakeKdbServer({ 0L }, { String login -> false })
        properties.port = server.port
        def pool = new KdbConfig(properties).kdbPool()

        when:
        pool.borrowObject()

        then:
        def e = thrown(c.KException)
        e.message == 'access'

        cleanup:
        pool?.close()
        server?.close()
    }

    def "an unreachable KDB fails the borrow instead of hanging"() {
        given:
        def closedPort = new ServerSocket(0).withCloseable { it.localPort }
        properties.port = closedPort
        def pool = new KdbConfig(properties).kdbPool()

        when:
        pool.borrowObject()

        then:
        thrown(IOException)

        cleanup:
        pool?.close()
    }
}
