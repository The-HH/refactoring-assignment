package com.example.homework.notification.channel;

import com.example.homework.notification.config.DispatchProperties;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.homework.notification.domain.DeliveryResult;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ChannelRegistryTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(ChannelRegistry.class, SimulatedChannelFactory.class);

    private final ApplicationContextRunner local = context.withPropertyValues("spring.profiles.active=local");

    @Test
    void emailBindsAllSettingsFromYaml() {
        local.run(app -> {
            DispatchProperties.ChannelSettings email = app.getBean(DispatchProperties.class).channels().get("EMAIL");
            assertThat(email.enabled()).isTrue();
            assertThat(email.provider()).isEqualTo("simulated");
            assertThat(email.targetFailureThreshold()).isEqualTo(10);
            assertThat(email.circuitBreaker().failureThreshold()).isEqualTo(3);
            assertThat(email.circuitBreaker().recoveryTime()).isEqualTo(Duration.ofSeconds(60));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"local", "test"})
    void developmentProfilesUseTheSameChannelsAndOutcomes(String profile) {
        context.withPropertyValues("spring.profiles.active=" + profile).run(app -> {
            ChannelRegistry registry = app.getBean(ChannelRegistry.class);
            assertThat(deliver(registry, " email ")).isEqualTo(DeliveryResult.CHANNEL_FAILURE);
            assertThat(deliver(registry, "SMS")).isEqualTo(DeliveryResult.SUCCESS);
            assertThat(deliver(registry, "PUSH")).isEqualTo(DeliveryResult.TARGET_FAILURE);
            assertThat(deliver(registry, "WHATSAPP")).isEqualTo(DeliveryResult.UNKNOWN_FAILURE);
            assertThat(registry.find("SLACK")).isEmpty();
        });
    }

    @ParameterizedTest
    @CsvSource({
            "EMAIL.provider=missing, Missing provider",
            "OTHER.provider=simulated, enabled flag is required",
            "OTHER.enabled=true, circuitBreaker",
            "EMAIL.target-failure-threshold=0, targetFailureThreshold",
            "SMS.circuit-breaker.failure-threshold=0, failureThreshold",
            "SMS.circuit-breaker.recovery-time=-1s, must be positive",
            "email.enabled=false, duplicate channel name"
    })
    void invalidConfigurationStopsStartup(String property, String reason) {
        local.withPropertyValues("notification.channels." + property).run(app -> {
            assertThat(app).hasFailed();
            assertThat(app.getStartupFailure()).hasStackTraceContaining(reason);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rate-limit.window=0s", "rate-limit.max-attempts=0", "history.default-limit=-1"
    })
    void invalidLimitsStopStartup(String property) {
        local.withPropertyValues("notification." + property).run(app -> assertThat(app).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "staging", "prod", "prod,local", "test,prod"})
    void simulationIsUnavailableOutsideDevelopment(String profiles) {
        context.withPropertyValues("spring.profiles.active=" + profiles,
                "notification.channels.EMAIL.provider=simulated",
                "notification.channels.EMAIL.result=SUCCESS",
                "notification.channels.SMS.enabled=false",
                "notification.channels.PUSH.enabled=false",
                "notification.channels.WHATSAPP.enabled=false").run(app -> {
            assertThat(app).hasFailed();
            assertThat(app.getStartupFailure()).hasStackTraceContaining("Missing provider for channel EMAIL");
        });
    }

    @Test
    void missingSimulationOutcomeStopsStartup() {
        local.withPropertyValues("notification.channels.OTHER.enabled=true",
                "notification.channels.OTHER.provider=simulated",
                "notification.channels.OTHER.target-failure-threshold=1",
                "notification.channels.OTHER.circuit-breaker.failure-threshold=1",
                "notification.channels.OTHER.circuit-breaker.recovery-time=1s").run(app -> {
            assertThat(app).hasFailed();
            assertThat(app.getStartupFailure()).hasStackTraceContaining("Simulated channel requires a result");
        });
    }

    private DeliveryResult deliver(ChannelRegistry registry, String name) {
        return registry.find(name).orElseThrow().adapter().deliver("recipient", "hello");
    }
}
