package com.bbh.itss.makerchat.servicekdb.performance

import com.bbh.itss.makerchat.servicekdb.api.KdbController
import com.bbh.itss.makerchat.servicekdb.config.KdbConfig
import com.bbh.itss.makerchat.servicekdb.config.KdbConfigProperties
import com.bbh.itss.makerchat.servicekdb.service.KdbService
import com.bbh.itss.makerchat.servicekdb.support.FakeKdbServer
import com.kx.c
import org.apache.commons.pool2.impl.GenericObjectPool
import org.springframework.http.HttpStatus
import spock.lang.Shared
import spock.lang.Specification

import java.time.LocalDate
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Guards the service's own work (pooling, IPC protocol, turning rows into text) against gross slowdowns.
 * KDB itself is the in-process fake, so the numbers say nothing about real query times.
 * The limits are far above what a laptop or a CI agent needs: a failure means a regression, not a busy machine.
 */
class KdbPerformanceSpec extends Specification {

    static final int BIG_TABLE_ROWS = 50_000
    static final int POOL_SIZE = 5

    @Shared AtomicInteger running = new AtomicInteger()
    @Shared AtomicInteger maxRunning = new AtomicInteger()
    @Shared c.Flip smallTable = table(10)
    @Shared c.Flip bigTable = table(BIG_TABLE_ROWS)
    @Shared FakeKdbServer kdb = new FakeKdbServer({ String query ->
        if (query.contains('big')) {
            return bigTable
        }
        if (query.contains('slow')) {
            maxRunning.accumulateAndGet(running.incrementAndGet(), Math.&max)
            try { sleep(5) } finally { running.decrementAndGet() }
        }
        smallTable
    })
    @Shared GenericObjectPool<c> pool
    @Shared KdbController controller

    static c.Flip table(int rows) {
        new c.Flip(['date', 'sym', 'account', 'volume'] as String[],
                [(0..<rows).collect { LocalDate.of(2026, 1, 1).plusDays(it % 365) } as LocalDate[],
                 (0..<rows).collect { it % 2 ? 'EURUSD' : 'USDJPY' } as String[],
                 (0..<rows).collect { 1000000L + it } as long[],
                 (0..<rows).collect { it * 1.25d } as double[]] as Object[])
    }

    static long percentile95(List<Long> millis) {
        millis.sort(false)[(int) Math.ceil(millis.size() * 0.95d) - 1]
    }

    def setupSpec() {
        pool = new KdbConfig(new KdbConfigProperties(host: 'localhost', port: kdb.port, username: 'perf', password: 'perf')).kdbPool()
        controller = new KdbController(new KdbService(pool))
        20.times { controller.query('select warm up', null) }
    }

    def cleanupSpec() {
        pool?.close()
        kdb?.close()
    }

    def "p95 of a small query stays under 250 ms"() {
        when:
        def durations = (1..300).collect {
            long start = System.nanoTime()
            assert controller.query('select small', null).statusCode == HttpStatus.OK
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        }
        println "small query: p95=${percentile95(durations)} ms, max=${durations.max()} ms over ${durations.size()} calls"

        then:
        percentile95(durations) < 250
    }

    def "40 callers share the 5 pooled connections without errors or long waits"() {
        given:
        def callers = Executors.newFixedThreadPool(40)
        def tasks = (1..400).collect {
            { ->
                long callStart = System.nanoTime()
                def result = controller.query('select slow', "perf-$it")
                [status: result.statusCode, millis: TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - callStart)]
            } as Callable<Map>
        }

        when:
        long start = System.nanoTime()
        def results = callers.invokeAll(tasks)*.get()
        long totalMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        println "400 calls from 40 callers: total=${totalMillis} ms, p95=${percentile95(results*.millis)} ms, " +
                "max parallel in KDB=${maxRunning.get()}"

        then:
        results*.status.every { it == HttpStatus.OK }
        maxRunning.get() in 2..POOL_SIZE
        percentile95(results*.millis) < 5_000
        totalMillis < 30_000

        cleanup:
        callers?.shutdownNow()
    }

    def "a table of 50 000 rows is read and mapped in under 10 seconds"() {
        when:
        def result = controller.query('select big', null)
        println "big table: ${result.body.rowCount} rows in ${result.body.durationMs} ms"

        then:
        result.statusCode == HttpStatus.OK
        result.body.rowCount == BIG_TABLE_ROWS
        result.body.dataTable.last() == [date: '2026-12-26', sym: 'EURUSD', account: '1049999', volume: '62498.75']
        result.body.durationMs < 10_000
    }
}
