package com.bbh.itss.makerchat.servicekdb.smoke

import com.bbh.itss.makerchat.servicekdb.ServiceKdbApplication
import com.bbh.itss.makerchat.servicekdb.api.KdbController
import com.bbh.itss.makerchat.servicekdb.config.KdbConfig
import com.bbh.itss.makerchat.servicekdb.config.KdbConfigProperties
import com.bbh.itss.makerchat.servicekdb.service.KdbService
import com.bbh.itss.makerchat.servicekdb.support.FakeKdbServer
import com.kx.c
import org.springdoc.core.configuration.SpringDocConfiguration
import org.springdoc.core.properties.SpringDocConfigProperties
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import spock.lang.Specification
import spock.lang.Unroll

import java.time.LocalDate

import static org.hamcrest.Matchers.containsInAnyOrder
import static org.hamcrest.Matchers.containsString
import static org.hamcrest.Matchers.greaterThanOrEqualTo
import static org.hamcrest.Matchers.hasKey
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Starts the web layer with the real controller, service, connection pool and kx driver against an
 * in-process fake KDB and checks that the service does its job end to end: query, q error, OpenAPI.
 * Only the web slice is loaded, so the spec behaves the same with and without the BBH-internal libraries.
 */
@WebMvcTest(KdbController)
@ContextConfiguration(classes = ServiceKdbApplication) // spock-spring 2.3 needs it to see a Spring spec on Spring 6
@Import([KdbService, KdbConfig, KdbConfigProperties])
@ImportAutoConfiguration([SpringDocConfiguration, SpringDocConfigProperties, SpringDocWebMvcConfiguration])
class KdbSmokeSpec extends Specification {

    static final FakeKdbServer KDB = new FakeKdbServer({ String query ->
        if (query.contains('missing_table')) {
            throw new IllegalArgumentException('missing_table')
        }
        new c.Flip(['date', 'sym', 'volume'] as String[],
                [[LocalDate.of(2026, 1, 30), LocalDate.of(2026, 1, 30)] as LocalDate[],
                 ['EURUSD', 'USDJPY'] as String[],
                 [1250000.5d, 730000d] as double[]] as Object[])
    })

    @DynamicPropertySource
    static void kdbProperties(DynamicPropertyRegistry registry) {
        registry.add('kdb.host') { 'localhost' }
        registry.add('kdb.port') { KDB.port }
        registry.add('kdb.username') { 'smoke' }
        registry.add('kdb.password') { 'secret' }
    }

    @Autowired
    MockMvc mvc

    def cleanupSpec() {
        KDB.close()
    }

    def "a query goes through the pool to KDB and comes back as a JSON table"() {
        given:
        def sql = "SELECT date, sym, SUM(volume) AS volume FROM trades WHERE date = DATE '2026-01-30' GROUP BY date, sym"

        expect:
        mvc.perform(post('/api/kdb/query').contentType(MediaType.APPLICATION_JSON).content(sql).header('X-Request-Id', 'smoke-1'))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath('$.columns').value(['date', 'sym', 'volume']))
                .andExpect(jsonPath('$.dataTable[0]').value([date: '2026-01-30', sym: 'EURUSD', volume: '1250000.5']))
                .andExpect(jsonPath('$.dataTable[1]').value([date: '2026-01-30', sym: 'USDJPY', volume: '730000']))
                .andExpect(jsonPath('$.rowCount').value(2))
                .andExpect(jsonPath('$.executedSql').value(sql))
                .andExpect(jsonPath('$.executedKdbSql').value('.s.e["' + sql + '"]'))
                .andExpect(jsonPath('$.traceId').value('smoke-1'))
                .andExpect(jsonPath('$.durationMs').value(greaterThanOrEqualTo(0)))
                .andExpect(jsonPath('$.error').doesNotExist())

        and: 'the driver logged in with the configured account and sent the q call'
        KDB.credentials.first() == 'smoke:secret'
        KDB.queries.contains('.s.e["' + sql + '"]' as String)
    }

    def "a q error answers 500 with the KDB message and the same connection keeps serving"() {
        given:
        mvc.perform(post('/api/kdb/query').content('select 1 from trades')).andExpect(status().isOk())
        def connectionsBefore = KDB.connectionCount

        expect:
        mvc.perform(post('/api/kdb/query').content('select * from missing_table').header('X-Request-Id', 'smoke-2'))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath('$.error').value('kdb error [traceId=smoke-2]: Request Error KDB: missing_table'))
                .andExpect(jsonPath('$.executedSql').value('select * from missing_table'))
                .andExpect(jsonPath('$.executedKdbSql').value('.s.e["select * from missing_table"]'))
                .andExpect(jsonPath('$.traceId').value('smoke-2'))
                .andExpect(jsonPath('$.dataTable').doesNotExist())

        and:
        mvc.perform(post('/api/kdb/query').content('select 1 from trades')).andExpect(status().isOk())
        KDB.connectionCount == connectionsBefore
    }

    @Unroll
    def "the body is taken as raw SQL when the caller declares #contentType"() {
        when:
        mvc.perform(post('/api/kdb/query').contentType(contentType).content('select "sym" from trades'))
                .andExpect(status().isOk())

        then:
        KDB.queries.last() == '.s.e["select \\"sym\\" from trades"]'

        where:
        contentType << [MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN]
    }

    @Unroll
    def "accented text sent as UTF-8 arrives intact when the body is declared as #contentType"() {
        given:
        def sql = "select sym from trades where city = 'Zürich'"

        when:
        mvc.perform(post('/api/kdb/query').header('Content-Type', contentType).content(sql.getBytes('UTF-8')))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.executedSql').value(sql))

        then:
        KDB.queries.last() == '.s.e["' + sql + '"]'

        where:
        contentType << ['application/json', 'text/plain', 'text/plain;charset=UTF-8']
    }

    def "OpenAPI describes the query endpoint and the response fields"() {
        expect:
        mvc.perform(get('/v3/api-docs'))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.info.title').value('Maker-chat service KDB'))
                .andExpect(jsonPath('$.paths["/api/kdb/query"].post.summary').value('Run a SQL query in KDB'))
                .andExpect(jsonPath('$.paths["/api/kdb/query"].post.requestBody.content').value(hasKey('text/plain')))
                .andExpect(jsonPath('$.paths["/api/kdb/query"].post.parameters[0].name').value('X-Request-Id'))
                .andExpect(jsonPath('$.paths["/api/kdb/query"].post.responses["200"].content["application/json"].schema["$ref"]')
                        .value(containsString('KdbResponse')))
                .andExpect(jsonPath('$.components.schemas.KdbResponse.properties.keys()').value(containsInAnyOrder(
                        'dataTable', 'columns', 'executedKdbSql', 'executedSql', 'error', 'traceId', 'durationMs', 'rowCount')))
    }
}
