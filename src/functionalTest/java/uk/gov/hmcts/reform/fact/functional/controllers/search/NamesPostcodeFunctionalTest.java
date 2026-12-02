package uk.gov.hmcts.reform.fact.functional.controllers.search;

import io.qameta.allure.Feature;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.fact.data.api.entities.CourtAddress;
import uk.gov.hmcts.reform.fact.data.api.entities.ServiceCentreAddress;
import uk.gov.hmcts.reform.fact.data.api.entities.types.AddressType;
import uk.gov.hmcts.reform.fact.data.api.os.OsData;
import uk.gov.hmcts.reform.fact.functional.helpers.AssertionHelper;
import uk.gov.hmcts.reform.fact.functional.helpers.TestDataHelper;
import uk.gov.hmcts.reform.fact.functional.http.HttpClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.OK;

@Feature("Names postcode fallback")
@DisplayName("Recognised postcodes without Places addresses")
public final class NamesPostcodeFunctionalTest {

    private static final HttpClient http = new HttpClient();
    private static final String POSTCODE = "EH2 4HH";
    private static final String TEST_PREFIX = "Test Names Fallback";

    @Test
    @DisplayName("Names-only postcode returns manual-entry metadata without address options")
    void shouldOfferManualEntryForExactNamesPostcode() throws Exception {
        final OsData data = TestDataHelper.fetchOsDataForPostcode(http, POSTCODE);

        assertThat(data.getResults()).isEmpty();
        assertThat(data.getPostcodeMetadata().isManualEntryRequired()).isTrue();
        assertThat(data.getPostcodeMetadata().isLargeUser()).isFalse();
        assertThat(data.getPostcodeMetadata().isTerminated()).isFalse();
    }

    @Test
    @DisplayName("Manual court address retains its postcode and resolved coordinates on create and update")
    void shouldPersistManualCourtAddressAndCoordinatesOnCreateAndUpdate() {
        final UUID courtId = TestDataHelper.createCourt(http, TEST_PREFIX + " Court");
        final String path = "/courts/" + courtId + "/v1/address";
        final CourtAddress address = CourtAddress.builder()
            .courtId(courtId)
            .addressLine1("126 George Street")
            .townCity("Edinburgh")
            .postcode(POSTCODE)
            .addressType(AddressType.VISIT_US)
            .build();

        final Response createResponse = http.doPost(path, address);
        AssertionHelper.assertStatus(createResponse, CREATED);
        assertSavedAddress(createResponse, "126 George Street");
        final UUID addressId = UUID.fromString(createResponse.jsonPath().getString("id"));
        final String addressPath = path + "/" + addressId;
        final Response getResponse = http.doGet(addressPath);
        AssertionHelper.assertStatus(getResponse, OK);
        assertSavedAddress(getResponse, "126 George Street");

        address.setAddressLine1("George House");
        final Response updateResponse = http.doPut(addressPath, address);
        AssertionHelper.assertStatus(updateResponse, OK);
        assertSavedAddress(updateResponse, "George House");
        final Response updatedGetResponse = http.doGet(addressPath);
        AssertionHelper.assertStatus(updatedGetResponse, OK);
        assertSavedAddress(updatedGetResponse, "George House");
    }

    @Test
    @DisplayName("Manual service-centre address retains its postcode and coordinates on create and update")
    void shouldPersistManualServiceCentreAddressAndCoordinatesOnCreateAndUpdate() {
        final UUID serviceCentreId = TestDataHelper.createServiceCentre(http, TEST_PREFIX + " Service Centre");
        final String path = "/service-centres/" + serviceCentreId + "/v1/address";
        final ServiceCentreAddress address = ServiceCentreAddress.builder()
            .serviceCentreId(serviceCentreId)
            .addressLine1("126 George Street")
            .townCity("Edinburgh")
            .postcode(POSTCODE)
            .addressType(AddressType.VISIT_US)
            .build();

        final Response createResponse = http.doPost(path, address);
        AssertionHelper.assertStatus(createResponse, CREATED);
        assertSavedAddress(createResponse, "126 George Street");
        final UUID addressId = UUID.fromString(createResponse.jsonPath().getString("id"));
        final String addressPath = path + "/" + addressId;
        final Response getResponse = http.doGet(addressPath);
        AssertionHelper.assertStatus(getResponse, OK);
        assertSavedAddress(getResponse, "126 George Street");

        address.setAddressLine1("George House");
        final Response updateResponse = http.doPut(addressPath, address);
        AssertionHelper.assertStatus(updateResponse, OK);
        assertSavedAddress(updateResponse, "George House");
        final Response updatedGetResponse = http.doGet(addressPath);
        AssertionHelper.assertStatus(updatedGetResponse, OK);
        assertSavedAddress(updatedGetResponse, "George House");
    }

    private void assertSavedAddress(Response response, String addressLine1) {
        assertThat(response.jsonPath().getString("postcode")).isEqualTo(POSTCODE);
        assertThat(response.jsonPath().getString("addressLine1")).isEqualTo(addressLine1);
        assertThat(response.jsonPath().getDouble("lat")).isBetween(55.9, 56.0);
        assertThat(response.jsonPath().getDouble("lon")).isBetween(-3.3, -3.1);
        assertThat(response.jsonPath().getString("osAddressUprn")).isNullOrEmpty();
    }

    @AfterAll
    static void cleanUpTestData() {
        http.doDelete("/testing-support/courts/name-prefix/" + TEST_PREFIX);
        http.doDelete("/testing-support/service-centres/name-prefix/" + TEST_PREFIX);
    }
}
