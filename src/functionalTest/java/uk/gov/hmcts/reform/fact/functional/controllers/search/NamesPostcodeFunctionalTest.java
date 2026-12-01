package uk.gov.hmcts.reform.fact.functional.controllers.search;

import io.qameta.allure.Feature;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.reform.fact.data.api.os.OsData;
import uk.gov.hmcts.reform.fact.functional.helpers.TestDataHelper;
import uk.gov.hmcts.reform.fact.functional.http.HttpClient;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Feature("Names postcode fallback")
@DisplayName("Recognised postcodes without Places addresses")
class NamesPostcodeFunctionalTest {

    private static final HttpClient HTTP = new HttpClient();
    private static final String POSTCODE = "EH2 4HH";
    private static final String TEST_PREFIX = "Test Names Fallback";

    @Test
    void shouldOfferManualEntryForExactNamesPostcode() throws Exception {
        OsData data = TestDataHelper.fetchOsDataForPostcode(HTTP, POSTCODE);

        assertThat(data.getResults()).isEmpty();
        assertThat(data.getPostcodeMetadata().isManualEntryRequired()).isTrue();
        assertThat(data.getPostcodeMetadata().isLargeUser()).isFalse();
        assertThat(data.getPostcodeMetadata().isTerminated()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"courts", "service-centres"})
    void shouldPersistManualAddressAndCoordinatesOnCreateAndUpdate(String locationType) {
        UUID locationId = "courts".equals(locationType)
            ? TestDataHelper.createCourt(HTTP, TEST_PREFIX + " Court")
            : TestDataHelper.createServiceCentre(HTTP, TEST_PREFIX + " Service Centre");
        String path = "/" + locationType + "/" + locationId + "/v1/address";
        String parentIdField = "courts".equals(locationType) ? "courtId" : "serviceCentreId";
        Map<String, Object> address = Map.of(
            parentIdField, locationId,
            "addressLine1", "126 George Street", "townCity", "Edinburgh",
            "postcode", POSTCODE, "addressType", "VISIT_US"
        );
        Response created = HTTP.doPost(path, address);
        assertThat(created.statusCode()).isEqualTo(201);
        assertSavedAddress(created, "126 George Street");
        String addressPath = path + "/" + created.jsonPath().getString("id");
        assertSavedAddress(HTTP.doGet(addressPath), "126 George Street");

        Response updated = HTTP.doPut(addressPath, Map.of(
            parentIdField, locationId,
            "addressLine1", "George House", "townCity", "Edinburgh",
            "postcode", POSTCODE, "addressType", "VISIT_US"
        ));
        assertThat(updated.statusCode()).isEqualTo(200);
        assertSavedAddress(updated, "George House");
        assertSavedAddress(HTTP.doGet(addressPath), "George House");
    }

    private void assertSavedAddress(Response response, String addressLine1) {
        assertThat(response.statusCode()).isIn(200, 201);
        assertThat(response.jsonPath().getString("postcode")).isEqualTo(POSTCODE);
        assertThat(response.jsonPath().getString("addressLine1")).isEqualTo(addressLine1);
        assertThat(response.jsonPath().getDouble("lat")).isBetween(55.9, 56.0);
        assertThat(response.jsonPath().getDouble("lon")).isBetween(-3.3, -3.1);
        assertThat(response.jsonPath().getString("osAddressUprn")).isNullOrEmpty();
    }

    @AfterAll
    static void cleanUp() {
        HTTP.doDelete("/testing-support/courts/name-prefix/" + TEST_PREFIX);
        HTTP.doDelete("/testing-support/service-centres/name-prefix/" + TEST_PREFIX);
    }
}
