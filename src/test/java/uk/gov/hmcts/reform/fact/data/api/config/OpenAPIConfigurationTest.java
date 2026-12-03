package uk.gov.hmcts.reform.fact.data.api.config;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.servers.ServerVariable;
import io.swagger.v3.oas.models.servers.ServerVariables;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

class OpenAPIConfigurationTest {

    @Test
    void contextLoads() {
        OpenAPI openApi = new OpenAPIConfiguration().openAPI();

        assertEquals("Fact Data API", openApi.getInfo().getTitle());
        assertEquals("v0.0.1", openApi.getInfo().getVersion());
        assertEquals("MIT", openApi.getInfo().getLicense().getName());
        assertEquals("https://opensource.org/licenses/MIT", openApi.getInfo().getLicense().getUrl());
        assertEquals("README", openApi.getExternalDocs().getDescription());
    }

    @Test
    void customizerAddsUserIdHeaderToNonTestingEndpointsOnly() {
        OpenAPI openApi = new OpenAPI()
            .path("/courts/v1", new PathItem().get(new Operation()))
            .path("/testing-support/demo", new PathItem().post(new Operation()));

        new OpenAPIConfiguration().openApiCustomizer().customise(openApi);

        assertThat(openApi.getPaths().get("/courts/v1").getGet().getParameters())
            .extracting(Parameter::getName)
            .contains("X-User-Id");
        assertThat(openApi.getPaths().get("/testing-support/demo").getPost().getParameters()).isNull();
    }

    @Test
    void apimAddsBothSchemesForEveryServerAndPreservesMetadata() {
        Server httpServer = new Server().url("http://localhost:8989/base").description("Local server")
            .variables(new ServerVariables().addServerVariable("version", new ServerVariable()._default("v1")));
        httpServer.setExtensions(Map.of("x-environment", "local"));
        Server httpsServer = new Server().url("https://example.com/{version}");
        OpenAPI openApi = new OpenAPI().paths(new Paths()).servers(List.of(httpServer, httpsServer));

        customiseApim(openApi);

        assertThat(openApi.getServers()).extracting(Server::getUrl).containsExactly(
            "http://localhost:8989/base", "https://example.com/{version}",
            "https://localhost:8989/base", "http://example.com/{version}"
        );
        assertThat(openApi.getServers().get(2))
            .usingRecursiveComparison().ignoringFields("url").isEqualTo(httpServer);
    }

    @Test
    void apimDoesNotDuplicateExistingSchemesOrAddServersForRelativeUrls() {
        OpenAPI openApi = new OpenAPI().paths(new Paths()).servers(List.of(
            new Server().url("http://example.com"),
            new Server().url("https://example.com"),
            new Server().url("/relative")
        ));

        customiseApim(openApi);
        customiseApim(openApi);

        assertThat(openApi.getServers()).extracting(Server::getUrl)
            .containsExactly("http://example.com", "https://example.com", "/relative");
    }

    @Test
    void apimLeavesAbsentServersUnchanged() {
        OpenAPI openApi = new OpenAPI().paths(new Paths());

        customiseApim(openApi);

        assertThat(openApi.getServers()).isNull();
    }

    @Test
    void defaultGroupLeavesServersUnchanged() {
        OpenAPI openApi = new OpenAPI().paths(new Paths())
            .servers(List.of(new Server().url("http://localhost:8989")));

        new OpenAPIConfiguration().defaultOpenApi().getOpenApiCustomizers()
            .forEach(customizer -> customizer.customise(openApi));

        assertThat(openApi.getServers()).extracting(Server::getUrl).containsExactly("http://localhost:8989");
    }

    private void customiseApim(OpenAPI openApi) {
        new OpenAPIConfiguration().groupedApimOpenApi().getOpenApiCustomizers()
            .forEach(customizer -> customizer.customise(openApi));
    }
}
