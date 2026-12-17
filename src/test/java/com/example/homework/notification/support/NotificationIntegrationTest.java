package com.example.homework.notification.support;

import com.example.homework.notification.persistence.NotificationTestData;

import org.junit.jupiter.api.BeforeEach;
import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "notification.persistence.enabled=false"
})
@Import({NotificationTestData.class, NotificationIntegrationTest.Transactions.class})
public abstract class NotificationIntegrationTest {
    @BeforeEach
    protected void resetState(@Autowired NotificationTestData data, @Autowired ApplicationContext context) {
        org.assertj.core.api.Assertions.assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
        data.reset();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Transactions {
        // Support the service's afterCommit callbacks without opening a JDBC connection.
        @Bean
        AbstractPlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override protected Object doGetTransaction() { return new Object(); }
                @Override protected void doBegin(Object tx, TransactionDefinition definition) {}
                @Override protected void doCommit(DefaultTransactionStatus status) {}
                @Override protected void doRollback(DefaultTransactionStatus status) {}
            };
        }
    }
}
