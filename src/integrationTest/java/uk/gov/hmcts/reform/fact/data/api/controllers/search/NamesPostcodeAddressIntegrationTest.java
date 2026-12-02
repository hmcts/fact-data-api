package uk.gov.hmcts.reform.fact.data.api.controllers.search;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.reform.fact.data.api.audit.AuditUserContext;
import uk.gov.hmcts.reform.fact.data.api.entities.Court;
import uk.gov.hmcts.reform.fact.data.api.entities.CourtAddress;
import uk.gov.hmcts.reform.fact.data.api.entities.Region;
import uk.gov.hmcts.reform.fact.data.api.entities.ServiceCentre;
import uk.gov.hmcts.reform.fact.data.api.entities.ServiceCentreAddress;
import uk.gov.hmcts.reform.fact.data.api.entities.types.AddressType;
import uk.gov.hmcts.reform.fact.data.api.os.OsData;
import uk.gov.hmcts.reform.fact.data.api.os.OsDpa;
import uk.gov.hmcts.reform.fact.data.api.os.OsFeignClient;
import uk.gov.hmcts.reform.fact.data.api.os.OsLpi;
import uk.gov.hmcts.reform.fact.data.api.os.OsNamesData;
import uk.gov.hmcts.reform.fact.data.api.os.OsResult;
import uk.gov.hmcts.reform.fact.data.api.repositories.CourtAddressRepository;
import uk.gov.hmcts.reform.fact.data.api.repositories.CourtRepository;
import uk.gov.hmcts.reform.fact.data.api.repositories.RegionRepository;
import uk.gov.hmcts.reform.fact.data.api.repositories.ServiceCentreAddressRepository;
import uk.gov.hmcts.reform.fact.data.api.repositories.ServiceCentreRepository;
import uk.gov.hmcts.reform.fact.data.api.security.AuthService;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Transactional
class NamesPostcodeAddressIntegrationTest {

    private static final String POSTCODE = "EH2 4HH";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private CourtRepository courtRepository;

    @Autowired
    private ServiceCentreRepository serviceCentreRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private CourtAddressRepository courtAddressRepository;

    @Autowired
    private ServiceCentreAddressRepository serviceCentreAddressRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private AuditUserContext auditUserContext;

    @MockitoBean
    private OsFeignClient osFeignClient;

    @MockitoBean
    private AuthService authService;

    @BeforeEach
    void setUp() {
        auditUserContext.suppressAudit();
        when(authService.isAdmin()).thenReturn(true);
        when(authService.canView()).thenReturn(true);
        when(osFeignClient.getOsNamesPostcodeData(POSTCODE, "LOCAL_TYPE:Postcode"))
            .thenReturn(new OsNamesData(List.of(new OsNamesData.Result(
                new OsNamesData.Entry(POSTCODE, "Postcode", 324847.0, 673842.0)
            ))));
    }

    @AfterEach
    void clearAuditContext() {
        auditUserContext.clear();
    }

    @ParameterizedTest
    @CsvSource({"courts,DPA", "courts,LPI", "courts,SECTOR",
        "service-centres,DPA", "service-centres,LPI", "service-centres,SECTOR"})
    void shouldOfferManualEntryAndPersistResolvedCoordinatesOnCreateAndUpdate(String locationType, String source)
        throws Exception {
        UUID locationId = createLocation(locationType);
        double latitude = "SECTOR".equals(source) ? 55.95 : 55.953;
        double longitude = "SECTOR".equals(source) ? -3.2 : -3.205;
        OsResult coordinateResult = "LPI".equals(source)
            ? OsResult.builder().lpi(OsLpi.builder().lat(latitude).lng(longitude).build()).build()
            : OsResult.builder().dpa(OsDpa.builder().lat(latitude).lng(longitude).build()).build();
        OsData coordinateData = OsData.builder().results(List.of(coordinateResult)).build();
        if ("SECTOR".equals(source)) {
            when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("EH2 4", 1)).thenReturn(coordinateData);
        } else {
            when(osFeignClient.getOsRadiusData("324847.0,673842.0", 50, "DPA,LPI", "EN", 1, "BNG"))
                .thenReturn(coordinateData);
        }

        mvc.perform(get("/search/address/v1/postcode/{postcode}", POSTCODE))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.results").isEmpty())
            .andExpect(jsonPath("$.postcodeMetadata.manualEntryRequired").value(true))
            .andExpect(jsonPath("$.postcodeMetadata.largeUser").value(false))
            .andExpect(jsonPath("$.postcodeMetadata.terminated").value(false));

        String path = "/" + locationType + "/" + locationId + "/v1/address";
        String response = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                .content(manualAddress(locationType, locationId, "126 George Street")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.postcode").value(POSTCODE))
            .andExpect(jsonPath("$.lat").value(latitude))
            .andExpect(jsonPath("$.lon").value(longitude))
            .andReturn().getResponse().getContentAsString();
        UUID addressId = UUID.fromString(mapper.readTree(response).get("id").asString());
        assertPersisted(locationType, addressId, "126 George Street", latitude, longitude);

        mvc.perform(put(path + "/" + addressId).contentType(MediaType.APPLICATION_JSON)
                .content(manualAddress(locationType, locationId, "George House")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.postcode").value(POSTCODE));
        assertPersisted(locationType, addressId, "George House", latitude, longitude);
        mvc.perform(get(path + "/" + addressId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.addressLine1").value("George House"))
            .andExpect(jsonPath("$.postcode").value(POSTCODE))
            .andExpect(jsonPath("$.lat").value(latitude))
            .andExpect(jsonPath("$.lon").value(longitude));
    }

    private String manualAddress(String locationType, UUID locationId, String addressLine1) {
        // Client-supplied coordinates must be replaced by the server's lookup.
        if ("courts".equals(locationType)) {
            return mapper.writeValueAsString(CourtAddress.builder()
                .courtId(locationId)
                .addressLine1(addressLine1)
                .townCity("Edinburgh")
                .postcode(POSTCODE)
                .addressType(AddressType.VISIT_US)
                .lat(BigDecimal.ZERO)
                .lon(BigDecimal.ZERO)
                .build());
        }
        return mapper.writeValueAsString(ServiceCentreAddress.builder()
            .serviceCentreId(locationId)
            .addressLine1(addressLine1)
            .townCity("Edinburgh")
            .postcode(POSTCODE)
            .addressType(AddressType.VISIT_US)
            .lat(BigDecimal.ZERO)
            .lon(BigDecimal.ZERO)
            .build());
    }

    private void assertPersisted(String locationType, UUID addressId, String line, double latitude, double longitude) {
        entityManager.flush();
        entityManager.clear();
        if ("courts".equals(locationType)) {
            CourtAddress saved = courtAddressRepository.findById(addressId).orElseThrow();
            assertThat(saved.getAddressLine1()).isEqualTo(line);
            assertThat(saved.getPostcode()).isEqualTo(POSTCODE);
            assertThat(saved.getLat()).isEqualByComparingTo(BigDecimal.valueOf(latitude));
            assertThat(saved.getLon()).isEqualByComparingTo(BigDecimal.valueOf(longitude));
        } else {
            ServiceCentreAddress saved = serviceCentreAddressRepository.findById(addressId).orElseThrow();
            assertThat(saved.getAddressLine1()).isEqualTo(line);
            assertThat(saved.getPostcode()).isEqualTo(POSTCODE);
            assertThat(saved.getLat()).isEqualByComparingTo(BigDecimal.valueOf(latitude));
            assertThat(saved.getLon()).isEqualByComparingTo(BigDecimal.valueOf(longitude));
        }
    }

    private UUID createLocation(String locationType) {
        Region region = regionRepository.saveAndFlush(Region.builder()
            .name("Names Fallback Test Region")
            .country("Scotland")
            .build());
        String slug = "names-fallback-" + UUID.randomUUID();
        if ("courts".equals(locationType)) {
            return courtRepository.saveAndFlush(Court.builder()
                .name("Names Fallback Test Court")
                .slug(slug)
                .open(true)
                .regionId(region.getId())
                .build()).getId();
        }
        return serviceCentreRepository.saveAndFlush(ServiceCentre.builder()
            .name("Names Fallback Test Service Centre")
            .slug(slug)
            .open(true)
            .regionId(region.getId())
            .build()).getId();
    }
}
