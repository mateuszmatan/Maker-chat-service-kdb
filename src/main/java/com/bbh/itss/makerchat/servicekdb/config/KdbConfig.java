package com.bbh.itss.makerchat.servicekdb.config;

import lombok.RequiredArgsConstructor;
import org.apache.commons.pool2.BasePooledObjectFactory;
import org.apache.commons.pool2.PooledObject;
import org.apache.commons.pool2.impl.DefaultPooledObject;
import org.apache.commons.pool2.impl.GenericObjectPool;
import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.springframework.context.annotation.Bean;
import com.kx.c;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.time.Duration;

@Configuration
@RequiredArgsConstructor
public class KdbConfig {

    private final KdbConfigProperties kdbConfigProperties;
    private static final int MAX_TOTAL_POOL_SIZE = 5;
    private static final int MAX_TOTAL_IDLE_POOL_SIZE = 2;
    private static final int MIN_TOTAL_IDLE_POOL_SIZE = 1;
    private static final Duration MAX_WAIT_FOR_CONNECTION = Duration.ofSeconds(30);
    private static final Duration MIN_EVICTABLE_CONNECTION = Duration.ofSeconds(30);


    @Bean
    public GenericObjectPool<c> kdbPool() {

        GenericObjectPoolConfig<c> poolConfig = new GenericObjectPoolConfig<>();
        poolConfig.setMaxTotal(MAX_TOTAL_POOL_SIZE);
        poolConfig.setMaxIdle(MAX_TOTAL_IDLE_POOL_SIZE);
        poolConfig.setMinIdle(MIN_TOTAL_IDLE_POOL_SIZE);
        poolConfig.setMaxWait(MAX_WAIT_FOR_CONNECTION); //how long thread will wait for a connection
        poolConfig.setTestOnBorrow(true);
        poolConfig.setJmxEnabled(false);
        poolConfig.setMinEvictableIdleDuration(MIN_EVICTABLE_CONNECTION); //how long a connection can be idle before eligible for closing/eviction


        return new GenericObjectPool<>(new BasePooledObjectFactory<c>() {
            @Override
            public c create() throws Exception {
                return new c(kdbConfigProperties.getHost(),
                        kdbConfigProperties.getPort(),
                        kdbConfigProperties.getUsername() + ":" + kdbConfigProperties.getPassword());
            }

            @Override
            public PooledObject<c> wrap(c conn) {
                return new DefaultPooledObject<>(conn);
            }

            @Override
            public boolean validateObject(PooledObject<c> p) {
                try {
                    p.getObject().k("1+1");
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }

            @Override
            public void destroyObject(PooledObject<c> p) throws IOException {
                p.getObject().close();
            }
        }, poolConfig);
    }
}
