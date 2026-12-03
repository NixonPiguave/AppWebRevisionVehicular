package com.revisionvehicular.backend.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

@Component
public class SiemSchemaInitializer implements InitializingBean {
    private final JdbcTemplate jdbc;

    public SiemSchemaInitializer(@Qualifier("siemJdbcTemplate") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void afterPropertiesSet() {
        new ResourceDatabasePopulator(new ClassPathResource("schema-siem.sql"))
                .execute(java.util.Objects.requireNonNull(jdbc.getDataSource()));
    }
}
