package uk.gov.hmcts.reform.fact.data.api.config.properties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class OsConfigurationPropertiesTest {

    @Test
    void shouldBindOsConfigurationFromApplicationYamlWithoutUnknownProperties() throws IOException {
        var sources = new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yaml"));
        new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class)
            .withPropertyValues("OS_KEY=test-api-key")
            .withInitializer(context -> sources.forEach(
                source -> context.getEnvironment().getPropertySources().addLast(source)))
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(OsConfigurationProperties.class);
                OsConfigurationProperties properties = context.getBean(OsConfigurationProperties.class);
                assertThat(properties.getKey()).isEqualTo("test-api-key");
                assertThat(properties.getEndpoint().getPostcodeSearch()).isEqualTo("/search/places/v1/postcode");
                assertThat(properties.getEndpoint().getNamesSearch()).isEqualTo("/search/names/v1/find");
                assertThat(properties.getEndpoint().getRadiusSearch()).isEqualTo("/search/places/v1/radius");
            });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(OsConfigurationProperties.class)
    static class TestConfiguration {
    }
}
