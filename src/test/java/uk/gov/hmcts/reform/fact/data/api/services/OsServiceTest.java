package uk.gov.hmcts.reform.fact.data.api.services;

import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import uk.gov.hmcts.reform.fact.data.api.entities.LocalAuthorityType;
import uk.gov.hmcts.reform.fact.data.api.entities.PostcodeReference;
import uk.gov.hmcts.reform.fact.data.api.errorhandling.exceptions.InvalidPostcodeException;
import uk.gov.hmcts.reform.fact.data.api.errorhandling.exceptions.OsProcessException;
import uk.gov.hmcts.reform.fact.data.api.os.OsData;
import uk.gov.hmcts.reform.fact.data.api.os.OsNamesData;
import uk.gov.hmcts.reform.fact.data.api.os.OsAddressCoordinates;
import uk.gov.hmcts.reform.fact.data.api.os.OsDpa;
import uk.gov.hmcts.reform.fact.data.api.os.OsHeader;
import uk.gov.hmcts.reform.fact.data.api.os.OsLpi;
import uk.gov.hmcts.reform.fact.data.api.os.OsResult;
import uk.gov.hmcts.reform.fact.data.api.os.OsLocationData;
import uk.gov.hmcts.reform.fact.data.api.os.OsFeignClient;
import uk.gov.hmcts.reform.fact.data.api.repositories.LocalAuthorityTypeRepository;
import uk.gov.hmcts.reform.fact.data.api.repositories.PostcodeReferenceRepository;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OsServiceTest {

    private static final String AUTHORITY_NAME = "Authority Name";
    private static final String OS_API_KEY = "not-a-real-os-api-key";

    @Mock
    private OsFeignClient osFeignClient;

    @Mock
    private LocalAuthorityTypeRepository localAuthorityTypeRepository;

    @Mock
    private PostcodeReferenceRepository postcodeReferenceRepository;

    @Mock
    private ObjectProvider<OsService> osServiceProvider;

    @InjectMocks
    private OsService osService;

    @BeforeEach
    void setUp() {
        lenient().when(osServiceProvider.getObject()).thenReturn(osService);
    }

    @Test
    void shouldReturnLocationDataWhenCustodianCodesMatch() {
        OsData osData = createOsData(List.of(123, 123), 51.501, -0.141);
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("SW1A 1", 1)).thenReturn(osData);
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(123))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name(AUTHORITY_NAME).build()));

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("sw1a 1aa");

        assertThat(result.getAuthorityName()).isEqualTo(AUTHORITY_NAME);
        assertThat(result.getLatitude()).isEqualTo(51.501);
        assertThat(result.getLongitude()).isEqualTo(-0.141);
        assertThat(result.getPostcode()).isEqualTo("SW1A 1");
        verify(localAuthorityTypeRepository, times(1)).findParentOrChildNameByCustodianCode(123);
        verify(postcodeReferenceRepository).findById("SW1A 1AA");
    }

    @Test
    void shouldUsePostcodeReferenceCoordinatesForCurrentLargeUserPostcode() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("M60 9DJ")
            .status("current")
            .largeUser(true)
            .introducedYearMonth("198001")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(53.480918)
            .longitude(-2.252671)
            .build();
        when(postcodeReferenceRepository.findById("M60 9DJ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("M60 9", 1))
            .thenReturn(OsData.builder().results(Collections.emptyList()).build());

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("m60 9dj");

        assertThat(result.getPostcode()).isEqualTo("M60 9DJ");
        assertThat(result.getAuthorityName()).isEmpty();
        assertThat(result.getLatitude()).isEqualTo(53.480918);
        assertThat(result.getLongitude()).isEqualTo(-2.252671);
        verify(osFeignClient).getOsPostcodeDataWithMaxResultsLimit("M60 9", 1);
    }

    @Test
    void shouldUsePostcodeReferenceCoordinatesWhenOsCustodianCodeHasNoAuthorityMapping() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("M60 9DJ")
            .status("current")
            .largeUser(true)
            .introducedYearMonth("198001")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(53.480918)
            .longitude(-2.252671)
            .build();
        when(postcodeReferenceRepository.findById("M60 9DJ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("M60 9", 1))
            .thenReturn(createOsData(List.of(7655), 53.481, -2.253));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(7655))
            .thenReturn(Optional.empty());

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("M60 9DJ");

        assertThat(result.getPostcode()).isEqualTo("M60 9DJ");
        assertThat(result.getAuthorityName()).isEmpty();
        assertThat(result.getLatitude()).isEqualTo(53.480918);
        assertThat(result.getLongitude()).isEqualTo(-2.252671);
        verify(osFeignClient).getOsPostcodeDataWithMaxResultsLimit("M60 9", 1);
    }

    @Test
    void shouldNotHideOtherOsProcessingErrorsWhenPostcodeReferenceCoordinatesExist() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("M60 9DJ")
            .status("current")
            .largeUser(true)
            .introducedYearMonth("198001")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(53.480918)
            .longitude(-2.252671)
            .build();
        when(postcodeReferenceRepository.findById("M60 9DJ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("M60 9", 1))
            .thenReturn(createOsData(List.of(111, 222), 53.481, -2.253));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(111))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name("Authority One").build()));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(222))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name("Authority Two").build()));

        assertThatThrownBy(() -> osService.getOsLonLatDistrictWithPostcodeReferenceFallback("M60 9DJ"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("resolve to different local authorities");
    }

    @Test
    void shouldUseExactPostcodeReferenceCoordinatesWhenOsReturnsAnotherAddressInTheSector() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("G2 8GT")
            .status("current")
            .largeUser(true)
            .introducedYearMonth("198001")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(55.858872)
            .longitude(-4.260375)
            .build();
        OsData sectorResult = createOsData(List.of(123), 55.8585, -4.2610);
        when(postcodeReferenceRepository.findById("G2 8GT")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("G2 8", 1)).thenReturn(sectorResult);
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(123))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name(AUTHORITY_NAME).build()));

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("G2 8GT");

        assertThat(result.getPostcode()).isEqualTo("G2 8GT");
        assertThat(result.getAuthorityName()).isEqualTo(AUTHORITY_NAME);
        assertThat(result.getLatitude()).isEqualTo(55.858872);
        assertThat(result.getLongitude()).isEqualTo(-4.260375);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldUseTerminatedCoordinatesAndRetainOsSectorAuthority(boolean largeUser) {
        PostcodeReference postcodeReference = terminatedPostcodeReference(largeUser);
        when(postcodeReferenceRepository.findById("B16 6TZ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("B16 6", 1))
            .thenReturn(createOsData(List.of(123), 52.48, -1.94));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(123))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name(AUTHORITY_NAME).build()));

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("b16 6tz");

        assertThat(result.getPostcode()).isEqualTo("B16 6TZ");
        assertThat(result.getAuthorityName()).isEqualTo(AUTHORITY_NAME);
        assertThat(result.getLatitude()).isEqualTo(52.473);
        assertThat(result.getLongitude()).isEqualTo(-1.93);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldUseTerminatedCoordinatesWhenOsSectorHasNoResults(boolean largeUser) {
        when(postcodeReferenceRepository.findById("B16 6TZ"))
            .thenReturn(Optional.of(terminatedPostcodeReference(largeUser)));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("B16 6", 1))
            .thenReturn(OsData.builder().results(List.of()).build());

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("B16 6TZ");

        assertThat(result.getPostcode()).isEqualTo("B16 6TZ");
        assertThat(result.getAuthorityName()).isEmpty();
        assertThat(result.getLatitude()).isEqualTo(52.473);
        assertThat(result.getLongitude()).isEqualTo(-1.93);
    }

    @Test
    void shouldUseTerminatedCoordinatesWhenOsSectorAuthorityIsUnmapped() {
        when(postcodeReferenceRepository.findById("B16 6TZ"))
            .thenReturn(Optional.of(terminatedPostcodeReference(false)));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("B16 6", 1))
            .thenReturn(createOsData(List.of(123), 52.48, -1.94));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(123)).thenReturn(Optional.empty());

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("B16 6TZ");

        assertThat(result.getAuthorityName()).isEmpty();
        assertThat(result.getLatitude()).isEqualTo(52.473);
        assertThat(result.getLongitude()).isEqualTo(-1.93);
    }

    @Test
    void shouldUseOsWhenCurrentLargeUserPostcodeHasNoReferenceCoordinates() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("JE3 4DJ")
            .status("current")
            .largeUser(true)
            .introducedYearMonth("198001")
            .coordinateQuality(9)
            .coordinatesAvailable(false)
            .build();
        when(postcodeReferenceRepository.findById("JE3 4DJ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("JE3 4", 1))
            .thenReturn(createOsData(List.of(123), 49.21, -2.13));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(123))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name(AUTHORITY_NAME).build()));

        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("JE3 4DJ");

        assertThat(result.getLatitude()).isEqualTo(49.21);
        assertThat(result.getLongitude()).isEqualTo(-2.13);
        assertThat(result.getAuthorityName()).isEqualTo(AUTHORITY_NAME);
    }

    @Test
    void shouldPreferFullPostcodeOsCoordinatesForPostcodeOnlySearch() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("M60 9DJ")
            .status("current")
            .largeUser(true)
            .coordinatesAvailable(true)
            .latitude(53.480918)
            .longitude(-2.252671)
            .build();
        when(postcodeReferenceRepository.findById("M60 9DJ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeData("M60 9DJ"))
            .thenReturn(createOsData(List.of(123), 53.4815, -2.2515));

        OsAddressCoordinates result =
            osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("M60 9DJ");

        assertThat(result.getLatitude()).isEqualTo(53.4815);
        assertThat(result.getLongitude()).isEqualTo(-2.2515);
    }

    @Test
    void shouldUseReferenceCoordinatesWhenFullPostcodeOsLookupFails() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("M60 9DJ")
            .status("current")
            .largeUser(true)
            .coordinatesAvailable(true)
            .latitude(53.480918)
            .longitude(-2.252671)
            .build();
        when(postcodeReferenceRepository.findById("M60 9DJ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeData("M60 9DJ"))
            .thenReturn(OsData.builder().results(Collections.emptyList()).build());

        OsAddressCoordinates result =
            osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("M60 9DJ");

        assertThat(result.getLatitude()).isEqualTo(53.480918);
        assertThat(result.getLongitude()).isEqualTo(-2.252671);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldUseTerminatedCoordinatesWhenFullPostcodeOsLookupFails(boolean largeUser) {
        PostcodeReference postcodeReference = terminatedPostcodeReference(largeUser);
        when(postcodeReferenceRepository.findById("B16 6TZ")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeData("B16 6TZ"))
            .thenReturn(OsData.builder().results(List.of()).build());

        OsAddressCoordinates result =
            osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("b16 6tz");

        assertThat(result).isEqualTo(new OsAddressCoordinates(52.473, -1.93));
        verify(osFeignClient).getOsPostcodeData("B16 6TZ");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPreferFullPostcodeOsCoordinatesForTerminatedPostcode(boolean largeUser) {
        when(postcodeReferenceRepository.findById("B16 6TZ"))
            .thenReturn(Optional.of(terminatedPostcodeReference(largeUser)));
        when(osFeignClient.getOsPostcodeData("B16 6TZ"))
            .thenReturn(createOsData(List.of(123), 52.48, -1.94));

        OsAddressCoordinates result =
            osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("B16 6TZ");

        assertThat(result).isEqualTo(new OsAddressCoordinates(52.48, -1.94));
    }

    @Test
    void shouldUseTerminatedCoordinatesWhenFullPostcodeOsCoordinatesAreInvalid() {
        when(postcodeReferenceRepository.findById("B16 6TZ"))
            .thenReturn(Optional.of(terminatedPostcodeReference(false)));
        when(osFeignClient.getOsPostcodeData("B16 6TZ"))
            .thenReturn(createOsData(List.of(123), 91.0, -1.94));

        OsAddressCoordinates result =
            osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("B16 6TZ");

        assertThat(result).isEqualTo(new OsAddressCoordinates(52.473, -1.93));
    }

    @ParameterizedTest
    @CsvSource(value = {
        "false, 52.473, -1.93",
        "true, null, -1.93",
        "true, 52.473, null",
        "true, NaN, -1.93",
        "true, 52.473, Infinity",
        "true, 91.0, -1.93",
        "true, 52.473, -181.0"
    }, nullValues = "null")
    void shouldRejectUnresolvableTerminatedPostcode(boolean available, Double latitude, Double longitude) {
        PostcodeReference reference = terminatedPostcodeReference(false);
        reference.setCoordinatesAvailable(available);
        reference.setLatitude(latitude);
        reference.setLongitude(longitude);
        when(postcodeReferenceRepository.findById("B16 6TZ")).thenReturn(Optional.of(reference));
        when(osFeignClient.getOsPostcodeData("B16 6TZ"))
            .thenReturn(OsData.builder().results(List.of()).build());
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("B16 6", 1))
            .thenReturn(OsData.builder().results(List.of()).build());

        assertThatThrownBy(() -> osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("B16 6TZ"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
        assertThatThrownBy(() -> osService.getOsLonLatDistrictWithPostcodeReferenceFallback("B16 6TZ"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
    }

    @Test
    void shouldUseOsForTerminatedPostcodeWithoutReferenceCoordinates() {
        PostcodeReference reference = terminatedPostcodeReference(false);
        reference.setCoordinatesAvailable(false);
        when(postcodeReferenceRepository.findById("B16 6TZ")).thenReturn(Optional.of(reference));
        when(osFeignClient.getOsPostcodeData("B16 6TZ"))
            .thenReturn(createOsData(List.of(123), 52.48, -1.94));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("B16 6", 1))
            .thenReturn(createOsData(List.of(123), 52.48, -1.94));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(123))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name(AUTHORITY_NAME).build()));

        assertThat(osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("B16 6TZ"))
            .isEqualTo(new OsAddressCoordinates(52.48, -1.94));
        OsLocationData result = osService.getOsLonLatDistrictWithPostcodeReferenceFallback("B16 6TZ");
        assertThat(result.getAuthorityName()).isEqualTo(AUTHORITY_NAME);
        assertThat(result.getLatitude()).isEqualTo(52.48);
        assertThat(result.getLongitude()).isEqualTo(-1.94);
    }

    @Test
    void shouldNotHideOsServiceErrorsForTerminatedPostcodes() {
        when(postcodeReferenceRepository.findById("B16 6TZ"))
            .thenReturn(Optional.of(terminatedPostcodeReference(false)));
        when(osFeignClient.getOsPostcodeData("B16 6TZ")).thenThrow(createFeignException(503));
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("B16 6", 1))
            .thenThrow(createFeignException(503));

        assertThatThrownBy(() -> osService.getOsAddressCoordinatesWithPostcodeReferenceFallback("B16 6TZ"))
            .isInstanceOf(OsProcessException.class);
        assertThatThrownBy(() -> osService.getOsLonLatDistrictWithPostcodeReferenceFallback("B16 6TZ"))
            .isInstanceOf(OsProcessException.class);
    }

    @Test
    void shouldReturnLocationDataWhenMultipleCodesResolveToSameAuthority() {
        OsData osData = createOsData(List.of(111, 222), 52.1, -1.2);
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("OX14 1", 1)).thenReturn(osData);
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(111))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name(AUTHORITY_NAME).build()));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(222))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name(AUTHORITY_NAME).build()));

        OsLocationData result = osService.getOsLonLatDistrictByPartial("OX14 1ZZ");

        assertThat(result.getAuthorityName()).isEqualTo(AUTHORITY_NAME);
        assertThat(result.getPostcode()).isEqualTo("OX14 1");
        verify(localAuthorityTypeRepository, times(1)).findParentOrChildNameByCustodianCode(111);
        verify(localAuthorityTypeRepository, times(1)).findParentOrChildNameByCustodianCode(222);
    }

    @Test
    void shouldThrowWhenMultipleCodesResolveToDifferentAuthorities() {
        OsData osData = createOsData(List.of(111, 222), 53.0, -2.0);
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("M1 1", 1)).thenReturn(osData);
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(111))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name("Authority One").build()));
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(222))
            .thenReturn(Optional.of(LocalAuthorityType.builder().name("Authority Two").build()));

        assertThatThrownBy(() -> osService.getOsLonLatDistrictByPartial("M1 1AA"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("resolve to different local authorities");
    }

    @Test
    void shouldThrowWhenNoCustodianCodesReturned() {
        OsData osData = createOsData(Collections.singletonList(null), 51.5, -0.1);
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("AB1 2", 1)).thenReturn(osData);

        assertThatThrownBy(() -> osService.getOsLonLatDistrictByPartial("AB1 2CD"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("No LOCAL_CUSTODIAN_CODE values returned from OS");
    }

    @Test
    void shouldThrowWhenAuthorityMissingForCustodianCode() {
        OsData osData = createOsData(List.of(7655), 54.0, -1.0);
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("B1", 1)).thenReturn(osData);
        when(localAuthorityTypeRepository.findParentOrChildNameByCustodianCode(7655))
            .thenReturn(Optional.empty());

        assertThatThrownBy(() -> osService.getOsLonLatDistrictByPartial("B1"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("No authority found for custodian code 7655");
    }

    @Test
    void shouldThrowInvalidPostcodeForMalformedLocationLookup() {
        assertThatThrownBy(() -> osService.getOsLonLatDistrictByPartial("INVALID"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("Invalid postcode format");
    }

    @Test
    void shouldReturnOsDataForFullPostcode() {
        OsData osData = createOsData(List.of(9876), 50.0, -0.1);
        osData.getResults().getFirst().getDpa().setAddress("JANE DOE STREET");
        when(osFeignClient.getOsPostcodeData("SW1A 1AA")).thenReturn(osData);

        OsData result = osService.getOsAddressByFullPostcode("SW1A 1AA");

        assertThat(result).isEqualTo(osData);
        assertThat(result.getResults().getFirst().getDpa().getAddress()).isEqualTo("JANE DOE STREET");
        assertThat(result.getPostcodeMetadata()).isNull();
    }

    @Test
    void shouldRetrieveEveryPageOfCombinedAdminAddressResults() {
        List<OsResult> firstPageResults = IntStream.range(0, 100)
            .mapToObj(index -> OsResult.builder()
                .dpa(OsDpa.builder().uprn("dpa-" + index).address("JANE DOE STREET").build())
                .build())
            .toList();
        OsData firstPage = OsData.builder()
            .header(OsHeader.builder().totalresults(101).offset(0).maxresults(100).build())
            .results(firstPageResults)
            .build();
        OsData secondPage = OsData.builder()
            .header(OsHeader.builder().totalresults(101).offset(100).maxresults(100).build())
            .results(List.of(OsResult.builder()
                .lpi(OsLpi.builder().uprn("lpi-100").address("COURT HOUSE").build()).build()))
            .build();

        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(firstPage);
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 100))
            .thenReturn(secondPage);

        OsData result = osService.getOsAdminAddressByFullPostcode("DH1 3RG");

        assertThat(result.getResults()).hasSize(101);
        assertThat(result.getResults().subList(0, 100))
            .allSatisfy(address -> assertThat(address.getDpa().getAddress()).isEqualTo("Jane Doe Street"));
        assertThat(result.getResults().getLast().getLpi().getAddress()).isEqualTo("Court House");
        assertThat(result.getHeader().getDataset()).isEqualTo("DPA,LPI");
        assertThat(result.getHeader().getTotalresults()).isEqualTo(101);
        assertThat(result.getPostcodeMetadata().isLargeUser()).isFalse();
        assertThat(result.getPostcodeMetadata().isTerminated()).isFalse();
        verify(osFeignClient).getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0);
        verify(osFeignClient).getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 100);
    }

    @Test
    void shouldAllowManualEntryForExactNamesPostcodeWithoutPlacesOrReferenceResults() {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(namesPostcode("eh24hh", "Postcode", 324847.0, 673842.0));

        OsData result = osService.getOsAdminAddressByFullPostcode("EH2 4HH");

        assertThat(result.getResults()).isEmpty();
        assertThat(result.getPostcodeMetadata().isManualEntryRequired()).isTrue();
        assertThat(result.getPostcodeMetadata().isLargeUser()).isFalse();
        assertThat(result.getPostcodeMetadata().isTerminated()).isFalse();
        verify(osFeignClient, never()).getOsRadiusData(
            anyString(), anyInt(),
            anyString(), anyString(),
            anyInt(), anyString()
        );
    }

    @ParameterizedTest
    @CsvSource({"EH2 4HJ,Postcode,324847,673842", "EH2 4HH,Town,324847,673842",
        "EH2 4HH,Postcode,,673842", "EH2 4HH,Postcode,324847,NaN",
        ",Postcode,324847,673842", "EH2 4HH,Postcode,324847,", "EH2 4HH,Postcode,NaN,673842"})
    void shouldRejectFuzzyOrUnusableNamesMatch(String name, String type, Double x, Double y) {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(namesPostcode(name, type, x, y));

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("EH2 4HH"))
            .isInstanceOf(InvalidPostcodeException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldSaveManualAddressUsingNearbyDpaOrLpiCoordinates(boolean lpi) {
        when(osFeignClient.getOsPostcodeData("EH2 4HH"))
            .thenReturn(OsData.builder().results(List.of()).build());
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(namesPostcode("EH2 4HH", "Postcode", 324847.0, 673842.0));
        OsResult nearby = lpi
            ? OsResult.builder().lpi(OsLpi.builder().lat(55.953).lng(-3.205).build()).build()
            : OsResult.builder().dpa(OsDpa.builder().lat(55.953).lng(-3.205).build()).build();
        when(osFeignClient.getOsRadiusData("324847.0,673842.0", 50, "DPA,LPI", "EN", 1, "BNG"))
            .thenReturn(OsData.builder().results(List.of(nearby)).build());

        Optional<OsAddressCoordinates> result =
            osService.getOsAdminAddressCoordinates("EH2 4HH", null, null, null);

        assertThat(result).isPresent();
        assertThat(result.get().getLatitude()).isEqualTo(55.953);
        assertThat(result.get().getLongitude()).isEqualTo(-3.205);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldUseSectorCoordinatesWhenRadiusHasNoUsableAddress(boolean invalidCoordinates) {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(namesPostcode("EH2 4HH", "Postcode", 324847.0, 673842.0));
        OsData nearby = invalidCoordinates
            ? OsData.builder().results(List.of(OsResult.builder()
                .dpa(OsDpa.builder().lat(Double.NaN).lng(-3.205).build()).build())).build()
            : OsData.builder().results(List.of()).build();
        when(osFeignClient.getOsRadiusData("324847.0,673842.0", 50, "DPA,LPI", "EN", 1, "BNG"))
            .thenReturn(nearby);
        when(osFeignClient.getOsPostcodeDataWithMaxResultsLimit("EH2 4", 1))
            .thenReturn(createOsData(List.of(123), 55.95, -3.2));

        Optional<OsAddressCoordinates> result =
            osService.getOsAdminAddressCoordinates("EH2 4HH", null, null, null);

        assertThat(result).isPresent();
        assertThat(result.get().getLatitude()).isEqualTo(55.95);
        assertThat(result.get().getLongitude()).isEqualTo(-3.2);
        verify(osFeignClient).getOsPostcodeDataWithMaxResultsLimit("EH2 4", 1);
    }

    @Test
    void shouldRejectManualSaveWhenRadiusAndSectorHaveNoUsableCoordinates() {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(namesPostcode("EH2 4HH", "Postcode", 324847.0, 673842.0));

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates("EH2 4HH", null, null, null))
            .isInstanceOf(InvalidPostcodeException.class);
    }

    @Test
    void shouldNotAcceptManualPostcodeWhenNamesOnlyReturnsFuzzyMatches() {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(namesPostcode("EH2 4HJ", "Postcode", 324847.0, 673842.0));

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates("EH2 4HH", null, null, null))
            .isInstanceOf(InvalidPostcodeException.class);
    }

    @Test
    void shouldPropagateNamesServiceFailureWithoutExposingApiKey() {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenThrow(FeignException.errorStatus("names", Response.builder()
                .status(503).reason("Unavailable")
                .request(Request.create(Request.HttpMethod.GET,
                    "https://api.os.uk/search/names/v1/find?key=" + OS_API_KEY,
                    Map.of(), null, new RequestTemplate()))
                .build()));

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("EH2 4HH"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageNotContaining(OS_API_KEY);
    }

    @Test
    void shouldRejectNamesResponseWithoutResults() {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(new OsNamesData(null));

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("EH2 4HH"))
            .isInstanceOf(InvalidPostcodeException.class);
    }

    @Test
    void shouldPropagateRadiusFailureWithoutExposingApiKeyOrFallingBackToSector() {
        when(osFeignClient.getOsNamesPostcodeData("EH2 4HH", "LOCAL_TYPE:Postcode"))
            .thenReturn(namesPostcode("EH2 4HH", "Postcode", 324847.0, 673842.0));
        when(osFeignClient.getOsRadiusData("324847.0,673842.0", 50, "DPA,LPI", "EN", 1, "BNG"))
            .thenThrow(FeignException.errorStatus("radius", Response.builder()
                .status(503).reason("Unavailable")
                .request(Request.create(Request.HttpMethod.GET,
                    "https://api.os.uk/search/places/v1/radius?key=" + OS_API_KEY,
                    Map.of(), null, new RequestTemplate()))
                .build()));

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates("EH2 4HH", null, null, null))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("OS Places radius")
            .hasMessageNotContaining(OS_API_KEY);
        verify(osFeignClient, never()).getOsPostcodeDataWithMaxResultsLimit(anyString(), anyInt());
    }

    private OsNamesData namesPostcode(String name, String type, Double x, Double y) {
        return new OsNamesData(List.of(new OsNamesData.Result(new OsNamesData.Entry(name, type, x, y))));
    }

    @Test
    void shouldStopAdminAddressLookupAtTheMaximumPageCount() {
        OsData page = OsData.builder()
            .header(OsHeader.builder().totalresults(101).build())
            .results(List.of(OsResult.builder().dpa(OsDpa.builder().uprn("uprn").build()).build()))
            .build();
        when(osFeignClient.getOsAdminPostcodeData(
            eq("DH1 3RG"), eq("DPA,LPI"), eq("EN"), eq(100), anyInt()
        )).thenReturn(page);

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("DH1 3RG"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("exceeded 100 pages");

        verify(osFeignClient, times(100)).getOsAdminPostcodeData(
            eq("DH1 3RG"), eq("DPA,LPI"), eq("EN"), eq(100), anyInt()
        );
    }

    @Test
    void shouldPreserveInvalidPostcodeBehaviourWhenCombinedLookupReturnsNoResults() {
        when(osFeignClient.getOsAdminPostcodeData("WR1 1EQ", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder().header(OsHeader.builder().totalresults(0).build()).results(null).build());

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("WR1 1EQ"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
    }

    @Test
    void shouldReturnNoAdminAddressOptionsForCurrentLargeUserPostcodeMissingFromOs() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("CW1 2DT")
            .status("current")
            .largeUser(true)
            .introducedYearMonth("198001")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(53.0977)
            .longitude(-2.438755)
            .build();
        when(postcodeReferenceRepository.findById("CW1 2DT")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsAdminPostcodeData("CW1 2DT", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder().header(OsHeader.builder().totalresults(0).build()).results(null).build());

        OsData result = osService.getOsAdminAddressByFullPostcode("CW1 2DT");

        assertThat(result.getResults()).isEmpty();
        assertThat(result.getHeader().getTotalresults()).isZero();
        assertThat(result.getHeader().getDataset()).isEqualTo("DPA,LPI");
        assertThat(result.getPostcodeMetadata().isLargeUser()).isTrue();
        assertThat(result.getPostcodeMetadata().isTerminated()).isFalse();
        verify(osFeignClient).getOsAdminPostcodeData("CW1 2DT", "DPA,LPI", "EN", 100, 0);
    }

    @Test
    void shouldStillReturnOsAdminOptionsForCurrentLargeUserPostcodePresentInOs() {
        when(postcodeReferenceRepository.findById("M60 9DJ")).thenReturn(Optional.of(
            PostcodeReference.builder().postcode("M60 9DJ").status("current").largeUser(true).build()
        ));
        OsResult osResult = OsResult.builder()
            .dpa(OsDpa.builder().uprn("10092011323").build())
            .build();
        when(osFeignClient.getOsAdminPostcodeData("M60 9DJ", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder()
                .header(OsHeader.builder().totalresults(1).build())
                .results(List.of(osResult))
                .build());

        OsData result = osService.getOsAdminAddressByFullPostcode("m60 9dj");

        assertThat(result.getResults()).containsExactly(osResult);
        assertThat(result.getPostcodeMetadata().isLargeUser()).isTrue();
        assertThat(result.getPostcodeMetadata().isTerminated()).isFalse();
        verify(postcodeReferenceRepository).findById("M60 9DJ");
        verify(osFeignClient).getOsAdminPostcodeData("M60 9DJ", "DPA,LPI", "EN", 100, 0);
    }

    @ParameterizedTest
    @CsvSource({"false, false", "false, true", "true, false", "true, true"})
    void shouldRequireManualEntryForTerminatedPostcodeWithoutCallingOs(
        boolean largeUser,
        boolean coordinatesAvailable
    ) {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("AB42 0LX")
            .status("terminated")
            .largeUser(largeUser)
            .introducedYearMonth("200401")
            .terminatedYearMonth("202607")
            .coordinateQuality(1)
            .coordinatesAvailable(coordinatesAvailable)
            .latitude(coordinatesAvailable ? 57.496557 : null)
            .longitude(coordinatesAvailable ? -1.912015 : null)
            .build();
        when(postcodeReferenceRepository.findById("AB42 0LX")).thenReturn(Optional.of(postcodeReference));

        OsData result = osService.getOsAdminAddressByFullPostcode("AB42 0LX");

        assertThat(result.getResults()).isEmpty();
        assertThat(result.getHeader().getTotalresults()).isZero();
        assertThat(result.getPostcodeMetadata().isLargeUser()).isEqualTo(largeUser);
        assertThat(result.getPostcodeMetadata().isTerminated()).isTrue();
        verify(postcodeReferenceRepository).findById("AB42 0LX");
        verify(osFeignClient, never()).getOsAdminPostcodeData("AB42 0LX", "DPA,LPI", "EN", 100, 0);
    }

    @Test
    void shouldPreserveInvalidPostcodeBehaviourWhenCombinedLookupReturnsNullPage() {
        when(osFeignClient.getOsAdminPostcodeData("WR1 1EQ", "DPA,LPI", "EN", 100, 0))
            .thenReturn(null);

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("WR1 1EQ"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
    }

    @Test
    void shouldUseReturnedResultCountWhenAdminResponseHasNoHeader() {
        OsResult result = OsResult.builder().dpa(OsDpa.builder().uprn("uprn").build()).build();
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder().results(List.of(result)).build());

        OsData response = osService.getOsAdminAddressByFullPostcode("DH1 3RG");

        assertThat(response.getResults()).containsExactly(result);
        assertThat(response.getHeader().getTotalresults()).isEqualTo(1);
    }

    @Test
    void shouldUseReturnedResultCountWhenAdminResponseHeaderHasNoTotalResults() {
        OsResult result = OsResult.builder().dpa(OsDpa.builder().uprn("uprn").build()).build();
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder()
                .header(OsHeader.builder().offset(0).maxresults(100).build())
                .results(List.of(result))
                .build());

        OsData response = osService.getOsAdminAddressByFullPostcode("DH1 3RG");

        assertThat(response.getResults()).containsExactly(result);
        assertThat(response.getHeader().getTotalresults()).isEqualTo(1);
    }

    @Test
    void shouldRejectIncompleteSelectedAddressIdentity() {
        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "LPI", null, "lpi-key"
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("must include both dataset and UPRN");
    }

    @Test
    void shouldRejectIncompleteSelectedAddressIdentityWhenDatasetIsBlank() {
        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", " ", "selected-uprn", null
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("must include both dataset and UPRN");
    }

    @Test
    void shouldRejectIncompleteSelectedAddressIdentityWhenOnlyLpiKeyIsProvided() {
        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", null, null, "selected-key"
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("must include both dataset and UPRN");
    }

    @Test
    void shouldResolveTheSelectedLpiRatherThanAnUnrelatedDpa() {
        OsData combined = OsData.builder()
            .header(OsHeader.builder().totalresults(2).build())
            .results(List.of(
                OsResult.builder().dpa(OsDpa.builder()
                    .uprn("dpa-uprn")
                    .lat(51.0)
                    .lng(-1.0)
                    .build()).build(),
                OsResult.builder().lpi(OsLpi.builder()
                    .uprn("selected-uprn")
                    .lpiKey("selected-key")
                    .lat(54.77)
                    .lng(-1.57)
                    .build()).build()
            ))
            .build();
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0)).thenReturn(combined);

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "LPI", "selected-uprn", "selected-key"
        );

        assertThat(result).contains(new OsAddressCoordinates(54.77, -1.57));
    }

    @Test
    void shouldResolveTheExactSelectedDpaRatherThanAnotherDpa() {
        OsData combined = OsData.builder()
            .header(OsHeader.builder().totalresults(2).build())
            .results(List.of(
                OsResult.builder().dpa(OsDpa.builder()
                    .uprn("unrelated-uprn")
                    .lat(51.0)
                    .lng(-1.0)
                    .build()).build(),
                OsResult.builder().dpa(OsDpa.builder()
                    .uprn("selected-uprn")
                    .lat(52.0)
                    .lng(-2.0)
                    .build()).build()
            ))
            .build();
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0)).thenReturn(combined);

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "DPA", "selected-uprn", null
        );

        assertThat(result).contains(new OsAddressCoordinates(52.0, -2.0));
    }

    @Test
    void shouldPreserveDpaCoordinateBehaviourWhenNoSelectionIdentityIsSupplied() {
        OsData dpaData = OsData.builder()
            .results(List.of(OsResult.builder().dpa(OsDpa.builder()
                .uprn("first-dpa")
                .lat(52.0)
                .lng(-1.0)
                .build()).build()))
            .build();
        when(osFeignClient.getOsPostcodeData("EC4N 4XY")).thenReturn(dpaData);

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "EC4N 4XY", null, null, null
        );

        assertThat(result).contains(new OsAddressCoordinates(52.0, -1.0));
        verify(osFeignClient).getOsPostcodeData("EC4N 4XY");
    }

    @Test
    void shouldUsePostcodeReferenceCoordinatesForManuallyEnteredLargeUserAddressMissingFromOs() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("CW1 2DT")
            .status("current")
            .largeUser(true)
            .introducedYearMonth("198001")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(53.0977)
            .longitude(-2.438755)
            .build();
        when(postcodeReferenceRepository.findById("CW1 2DT")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeData("CW1 2DT"))
            .thenReturn(OsData.builder().results(Collections.emptyList()).build());

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "CW1 2DT", null, null, null
        );

        assertThat(result).contains(new OsAddressCoordinates(53.0977, -2.438755));
        verify(osFeignClient).getOsPostcodeData("CW1 2DT");
    }

    @Test
    void shouldUsePostcodeReferenceCoordinatesWhenOsResultHasNoDpa() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("CW1 2DT")
            .status("current")
            .largeUser(true)
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(53.0977)
            .longitude(-2.438755)
            .build();
        when(postcodeReferenceRepository.findById("CW1 2DT")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeData("CW1 2DT"))
            .thenReturn(OsData.builder()
                .results(List.of(OsResult.builder().lpi(OsLpi.builder().uprn("uprn").build()).build()))
                .build());

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "CW1 2DT", null, null, null
        );

        assertThat(result).contains(new OsAddressCoordinates(53.0977, -2.438755));
    }

    @Test
    void shouldUsePostcodeReferenceCoordinatesWhenOsDpaCoordinatesAreInvalid() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("CW1 2DT")
            .status("current")
            .largeUser(true)
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(53.0977)
            .longitude(-2.438755)
            .build();
        when(postcodeReferenceRepository.findById("CW1 2DT")).thenReturn(Optional.of(postcodeReference));
        when(osFeignClient.getOsPostcodeData("CW1 2DT"))
            .thenReturn(OsData.builder()
                .results(List.of(OsResult.builder().dpa(OsDpa.builder()
                    .uprn("uprn")
                    .lat(91.0)
                    .lng(-2.438755)
                    .build()).build()))
                .build());

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "CW1 2DT", null, null, null
        );

        assertThat(result).contains(new OsAddressCoordinates(53.0977, -2.438755));
    }

    @Test
    void shouldPreferOsCoordinatesForManuallyEnteredLargeUserAddressWhenOsHasADpa() {
        OsData dpaData = OsData.builder()
            .results(List.of(OsResult.builder().dpa(OsDpa.builder()
                .uprn("10092011323")
                .lat(53.4808)
                .lng(-2.2525)
                .build()).build()))
            .build();
        when(osFeignClient.getOsPostcodeData("M60 9DJ")).thenReturn(dpaData);

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "M60 9DJ", null, null, null
        );

        assertThat(result).contains(new OsAddressCoordinates(53.4808, -2.2525));
        verify(postcodeReferenceRepository).findById("M60 9DJ");
    }

    @Test
    void shouldUsePostcodeReferenceCoordinatesForManuallyEnteredTerminatedAddress() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("AB42 0LX")
            .status("terminated")
            .largeUser(false)
            .introducedYearMonth("200401")
            .terminatedYearMonth("202607")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(57.496557)
            .longitude(-1.912015)
            .build();
        when(postcodeReferenceRepository.findById("AB42 0LX")).thenReturn(Optional.of(postcodeReference));

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "AB42 0LX", null, null, null
        );

        assertThat(result).contains(new OsAddressCoordinates(57.496557, -1.912015));
        verify(osFeignClient, never()).getOsPostcodeData("AB42 0LX");
    }

    @Test
    void shouldRejectOsSelectionForTerminatedPostcodeAndRequireManualEntry() {
        PostcodeReference postcodeReference = PostcodeReference.builder()
            .postcode("AB42 0LX")
            .status("terminated")
            .largeUser(false)
            .introducedYearMonth("200401")
            .terminatedYearMonth("202607")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(57.496557)
            .longitude(-1.912015)
            .build();
        when(postcodeReferenceRepository.findById("AB42 0LX")).thenReturn(Optional.of(postcodeReference));

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "AB42 0LX", "DPA", "100000001", null
        ))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("requires manual address entry");

        verify(osFeignClient, never()).getOsAdminPostcodeData("AB42 0LX", "DPA,LPI", "EN", 100, 0);
    }

    @Test
    void shouldRejectASelectedRecordThatDoesNotMatchTheCurrentOsResponse() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder()
                .header(OsHeader.builder().totalresults(1).build())
                .results(List.of(OsResult.builder().lpi(OsLpi.builder().uprn("different-uprn").build()).build()))
                .build());

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "LPI", "tampered-uprn", null
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("no longer available");
    }

    @Test
    void shouldRejectASelectedLpiRecordWhenLpiKeyDoesNotMatch() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder()
                .header(OsHeader.builder().totalresults(1).build())
                .results(List.of(OsResult.builder().lpi(OsLpi.builder()
                    .uprn("selected-uprn")
                    .lpiKey("different-key")
                    .build()).build()))
                .build());

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "LPI", "selected-uprn", "selected-key"
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("no longer available");
    }

    @Test
    void shouldRejectSelectedAddressWhenResolvedAdminResultsListIsNull() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder().results(null).build());

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "DPA", "selected-uprn", null
        ))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
    }

    @Test
    void shouldRejectASelectedDpaThatDoesNotMatchTheCurrentOsResponse() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder()
                .header(OsHeader.builder().totalresults(1).build())
                .results(List.of(OsResult.builder().dpa(OsDpa.builder().uprn("different-uprn").build()).build()))
                .build());

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "DPA", "tampered-uprn", null
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("no longer available");
    }

    @Test
    void shouldRejectUnsupportedSelectedAddressDataset() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenReturn(OsData.builder()
                .header(OsHeader.builder().totalresults(1).build())
                .results(List.of(OsResult.builder().dpa(OsDpa.builder().uprn("uprn").build()).build()))
                .build());

        assertThatThrownBy(() -> osService.getOsAdminAddressCoordinates(
            "DH1 3RG", "unsupported", "uprn", null
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unsupported OS address dataset");
    }

    @Test
    void shouldReturnEmptyWhenManualAddressLookupHasNoDpaRecord() {
        when(osFeignClient.getOsPostcodeData("DH1 3RG"))
            .thenReturn(OsData.builder()
                .results(List.of(OsResult.builder().lpi(OsLpi.builder().uprn("uprn").build()).build()))
                .build());

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "DH1 3RG", null, null, null
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldIgnoreOutOfRangeCoordinates() {
        OsData combined = OsData.builder()
            .header(OsHeader.builder().totalresults(1).build())
            .results(List.of(OsResult.builder().lpi(OsLpi.builder()
                .uprn("uprn")
                .lat(91.0)
                .lng(-1.0)
                .build()).build()))
            .build();
        when(osFeignClient.getOsAdminPostcodeData("EH2 4HH", "DPA,LPI", "EN", 100, 0)).thenReturn(combined);

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            "EH2 4HH", "LPI", "uprn", null
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldIgnoreInvalidCoordinatePairs() {
        assertSelectedLpiCoordinatesAreEmpty("EH2 4AA", null, -1.0);
        assertSelectedLpiCoordinatesAreEmpty("EH2 4AB", 51.0, null);
        assertSelectedLpiCoordinatesAreEmpty("EH2 4AC", Double.NaN, -1.0);
        assertSelectedLpiCoordinatesAreEmpty("EH2 4AD", 51.0, Double.NEGATIVE_INFINITY);
        assertSelectedLpiCoordinatesAreEmpty("EH2 4AE", -90.1, -1.0);
        assertSelectedLpiCoordinatesAreEmpty("EH2 4AF", 51.0, -180.1);
        assertSelectedLpiCoordinatesAreEmpty("EH2 4AG", 51.0, 180.1);
    }

    @Test
    void shouldThrowInvalidPostcodeWhenOsReturnsNoResults() {
        OsData osData = OsData.builder().results(List.of()).build();
        when(osFeignClient.getOsPostcodeData("SW1A 1AA")).thenReturn(osData);

        assertThatThrownBy(() -> osService.getOsAddressByFullPostcode("SW1A 1AA"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
    }

    @Test
    void shouldThrowInvalidPostcodeWhenOsReturnsNullResults() {
        OsData osData = OsData.builder().results(null).build();
        when(osFeignClient.getOsPostcodeData("SW1A 1AA")).thenReturn(osData);

        assertThatThrownBy(() -> osService.getOsAddressByFullPostcode("SW1A 1AA"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
    }

    @Test
    void shouldThrowInvalidPostcodeWhenOsReturnsNullData() {
        when(osFeignClient.getOsPostcodeData("SW1A 1AA")).thenReturn(null);

        assertThatThrownBy(() -> osService.getOsAddressByFullPostcode("SW1A 1AA"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("No address results returned from OS");
    }

    @Test
    void shouldThrowInvalidPostcodeWhenOsRejectsPostcode() {
        when(osFeignClient.getOsPostcodeData("SW1A 1AA"))
            .thenThrow(createFeignException(400));

        assertThatThrownBy(() -> osService.getOsAddressByFullPostcode("SW1A 1AA"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("OS rejected postcode SW1A 1AA with status 400")
            .hasMessageContaining("api.os.uk")
            .hasMessageContaining("key=[REDACTED]")
            .hasMessageNotContaining(OS_API_KEY);
    }

    @Test
    void shouldThrowOsProcessExceptionWhenOsCallFails() {
        when(osFeignClient.getOsPostcodeData("SW1A 1AA"))
            .thenThrow(createFeignException(503));

        assertThatThrownBy(() -> osService.getOsAddressByFullPostcode("SW1A 1AA"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("Error calling Ordnance Survey")
            .hasMessageContaining("api.os.uk")
            .hasMessageContaining("key=[REDACTED]")
            .hasMessageNotContaining(OS_API_KEY);
    }

    @Test
    void shouldThrowInvalidPostcodeWhenAdminAddressLookupIsRejected() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenThrow(createFeignException(400));

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("DH1 3RG"))
            .isInstanceOf(InvalidPostcodeException.class)
            .hasMessageContaining("OS rejected postcode DH1 3RG with status 400")
            .hasMessageContaining("key=[REDACTED]")
            .hasMessageNotContaining(OS_API_KEY);
    }

    @Test
    void shouldThrowOsProcessExceptionWhenAdminAddressLookupFails() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenThrow(createFeignException(503));

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("DH1 3RG"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("Error calling Ordnance Survey")
            .hasMessageContaining("key=[REDACTED]")
            .hasMessageNotContaining(OS_API_KEY);
    }

    @Test
    void shouldHandleFeignExceptionWithStatusBelowFourHundredForAdminAddressLookup() {
        when(osFeignClient.getOsAdminPostcodeData("DH1 3RG", "DPA,LPI", "EN", 100, 0))
            .thenThrow(createFeignException(301));

        assertThatThrownBy(() -> osService.getOsAdminAddressByFullPostcode("DH1 3RG"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("Error calling Ordnance Survey");
    }

    @Test
    void shouldHandleFeignExceptionWithStatusBelowFourHundred() {
        when(osFeignClient.getOsPostcodeData("SW1A 1AA"))
            .thenThrow(createFeignException(301));

        assertThatThrownBy(() -> osService.getOsAddressByFullPostcode("SW1A 1AA"))
            .isInstanceOf(OsProcessException.class)
            .hasMessageContaining("Error calling Ordnance Survey");
    }

    @Test
    void shouldHandleNullOrEmptyCustodianCodes() {
        assertThat(invokeAreCustodianCodesTheSame(null)).isFalse();
        assertThat(invokeAreCustodianCodesTheSame(Collections.emptyList())).isFalse();
    }

    @Test
    void shouldValidatePostcodesCorrectly() {
        assertTrue(osService.isValidOsPostcode("SW1A 1AA"));
        assertThat(osService.isValidOsPostcode("NOT-A-POSTCODE")).isFalse();
    }

    private OsData createOsData(List<Integer> custodianCodes, double lat, double lng) {
        List<OsResult> results = custodianCodes.stream()
            .map(code -> OsResult.builder()
                .dpa(OsDpa.builder()
                    .localCustodianCode(code)
                    .lat(lat)
                    .lng(lng)
                    .build())
                .build())
            .toList();

        return OsData.builder()
            .results(results)
            .build();
    }

    private boolean invokeAreCustodianCodesTheSame(List<Integer> codes) {
        try {
            Method method = OsService.class.getDeclaredMethod("areCustodianCodesTheSame", List.class);
            method.setAccessible(true);
            return (boolean) method.invoke(osService, codes);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void assertSelectedLpiCoordinatesAreEmpty(String postcode, Double lat, Double lng) {
        OsData combined = OsData.builder()
            .header(OsHeader.builder().totalresults(1).build())
            .results(List.of(OsResult.builder().lpi(OsLpi.builder()
                .uprn("uprn")
                .lat(lat)
                .lng(lng)
                .build()).build()))
            .build();
        when(osFeignClient.getOsAdminPostcodeData(postcode, "DPA,LPI", "EN", 100, 0)).thenReturn(combined);

        Optional<OsAddressCoordinates> result = osService.getOsAdminAddressCoordinates(
            postcode, "LPI", "uprn", null
        );

        assertThat(result).isEmpty();
    }

    private PostcodeReference terminatedPostcodeReference(boolean largeUser) {
        return PostcodeReference.builder()
            .postcode("B16 6TZ")
            .status("terminated")
            .largeUser(largeUser)
            .introducedYearMonth("198001")
            .terminatedYearMonth("201804")
            .coordinateQuality(1)
            .coordinatesAvailable(true)
            .latitude(52.473)
            .longitude(-1.93)
            .build();
    }

    private FeignException createFeignException(int status) {
        Request request = Request.create(
            Request.HttpMethod.GET,
            "https://api.os.uk/search/places/v1/postcode?postcode=SW1A%201AA&key=" + OS_API_KEY,
            Map.of(),
            null,
            new RequestTemplate()
        );

        Response response = Response.builder()
            .status(status)
            .reason("status reason")
            .request(request)
            .build();

        return FeignException.errorStatus("os-client", response);
    }
}
