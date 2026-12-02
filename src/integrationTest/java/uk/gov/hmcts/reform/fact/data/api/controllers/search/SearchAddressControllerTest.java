package uk.gov.hmcts.reform.fact.data.api.controllers.search;

import io.qameta.allure.Feature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import uk.gov.hmcts.reform.fact.data.api.os.OsData;
import uk.gov.hmcts.reform.fact.data.api.os.OsDpa;
import uk.gov.hmcts.reform.fact.data.api.os.OsLpi;
import uk.gov.hmcts.reform.fact.data.api.os.OsPostcodeMetadata;
import uk.gov.hmcts.reform.fact.data.api.os.OsResult;
import uk.gov.hmcts.reform.fact.data.api.services.OsService;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Feature("Search Address Controller")
@DisplayName("Search Address Controller")
@WebMvcTest(SearchAddressController.class)
@AutoConfigureMockMvc(addFilters = false)
class SearchAddressControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OsService osService;

    @Test
    @DisplayName("GET /search/address/v1/postcode/{postcode} returns OS address data")
    void getAddressByPostcodeReturnsOk() throws Exception {
        OsData osData = OsData.builder()
            .results(List.of(
                OsResult.builder()
                    .dpa(OsDpa.builder()
                        .lat(51.501)
                        .lng(-0.141)
                        .build())
                    .build(),
                OsResult.builder()
                    .lpi(OsLpi.builder()
                        .uprn("100023336956")
                        .lpiKey("12345L")
                        .postcodeLocator("SW1A 1AA")
                        .build())
                    .build()
            ))
            .postcodeMetadata(OsPostcodeMetadata.builder().largeUser(false).terminated(false).build())
            .build();

        when(osService.getOsAdminAddressByFullPostcode("SW1A 1AA")).thenReturn(osData);

        mockMvc.perform(get("/search/address/v1/postcode/{postcode}", "SW1A 1AA"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.results[0].DPA.LAT").value(51.501))
            .andExpect(jsonPath("$.results[0].DPA.LNG").value(-0.141))
            .andExpect(jsonPath("$.results[1].LPI.UPRN").value("100023336956"))
            .andExpect(jsonPath("$.results[1].LPI.LPI_KEY").value("12345L"))
            .andExpect(jsonPath("$.results[1].LPI.POSTCODE_LOCATOR").value("SW1A 1AA"))
            .andExpect(jsonPath("$.postcodeMetadata.largeUser").value(false))
            .andExpect(jsonPath("$.postcodeMetadata.terminated").value(false));
    }

    @ParameterizedTest
    @CsvSource({"true, false", "false, true", "true, true"})
    void getAddressByPostcodeIncludesMetadataForEmptyResults(boolean largeUser, boolean terminated) throws Exception {
        when(osService.getOsAdminAddressByFullPostcode("SW1A 1AA")).thenReturn(OsData.builder()
            .results(List.of())
            .postcodeMetadata(OsPostcodeMetadata.builder().largeUser(largeUser).terminated(terminated).build())
            .build());

        mockMvc.perform(get("/search/address/v1/postcode/{postcode}", "SW1A 1AA"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.results").isEmpty())
            .andExpect(jsonPath("$.postcodeMetadata.length()").value(3))
            .andExpect(jsonPath("$.postcodeMetadata.largeUser").value(largeUser))
            .andExpect(jsonPath("$.postcodeMetadata.terminated").value(terminated));
    }

    @Test
    void getRecognisedPostcodeWithoutAddressesIncludesManualEntryMetadata() throws Exception {
        when(osService.getOsAdminAddressByFullPostcode("EH2 4HH")).thenReturn(OsData.builder()
            .results(List.of())
            .postcodeMetadata(OsPostcodeMetadata.builder().manualEntryRequired(true).build())
            .build());

        mockMvc.perform(get("/search/address/v1/postcode/{postcode}", "EH2 4HH"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.results").isEmpty())
            .andExpect(jsonPath("$.postcodeMetadata.manualEntryRequired").value(true))
            .andExpect(jsonPath("$.postcodeMetadata.largeUser").value(false))
            .andExpect(jsonPath("$.postcodeMetadata.terminated").value(false));
    }

    @Test
    @DisplayName("GET /search/address/v1/postcode/{postcode} returns 400 for invalid postcode")
    void getAddressByPostcodeReturnsBadRequestForInvalidPostcode() throws Exception {
        mockMvc.perform(get("/search/address/v1/postcode/{postcode}", "SW1A1AA"))
            .andExpect(status().isBadRequest());
    }
}
