package uk.gov.hmcts.reform.fact.data.api.services;

import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import uk.gov.hmcts.reform.fact.data.api.config.CacheConfiguration;
import uk.gov.hmcts.reform.fact.data.api.entities.PostcodeReference;
import uk.gov.hmcts.reform.fact.data.api.errorhandling.exceptions.InvalidPostcodeException;
import uk.gov.hmcts.reform.fact.data.api.errorhandling.exceptions.OsCustodianCodeNotMappedException;
import uk.gov.hmcts.reform.fact.data.api.errorhandling.exceptions.OsProcessException;
import uk.gov.hmcts.reform.fact.data.api.os.OsAddressCoordinates;
import uk.gov.hmcts.reform.fact.data.api.os.OsAddressFormatter;
import uk.gov.hmcts.reform.fact.data.api.os.OsData;
import uk.gov.hmcts.reform.fact.data.api.os.OsDpa;
import uk.gov.hmcts.reform.fact.data.api.os.OsFeignClient;
import uk.gov.hmcts.reform.fact.data.api.os.OsHeader;
import uk.gov.hmcts.reform.fact.data.api.os.OsLpi;
import uk.gov.hmcts.reform.fact.data.api.os.OsLocationData;
import uk.gov.hmcts.reform.fact.data.api.os.OsNamesData;
import uk.gov.hmcts.reform.fact.data.api.os.OsPostcodeMetadata;
import uk.gov.hmcts.reform.fact.data.api.os.OsResult;
import uk.gov.hmcts.reform.fact.data.api.repositories.LocalAuthorityTypeRepository;
import uk.gov.hmcts.reform.fact.data.api.repositories.PostcodeReferenceRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class OsService {

    private final OsFeignClient osFeignClient;
    private final LocalAuthorityTypeRepository localAuthorityTypeRepository;
    private final PostcodeReferenceRepository postcodeReferenceRepository;
    private final ObjectProvider<OsService> osServiceProvider;
    private static final Pattern POSTCODE_PATTERN =
        Pattern.compile(
            "^([A-Z]{1,2}\\d[\\dA-Z]?)(?:\\s+(\\d[A-Z]{0,2}))?$",
            Pattern.CASE_INSENSITIVE
        );
    private static final Pattern OS_API_KEY_QUERY_PARAMETER_PATTERN =
        Pattern.compile("([?&]key=)[^&\\]\\s]+", Pattern.CASE_INSENSITIVE);
    private static final String ADMIN_DATASETS = "DPA,LPI";
    private static final String ADMIN_LANGUAGE = "EN";
    private static final int ADMIN_PAGE_SIZE = 100;
    private static final int ADMIN_RADIUS_METRES = 50;
    private static final int MAX_ADMIN_PAGES = 100;

    /**
     * For the frontend logic. Take in the full postcode and provide a search
     * based on the outward code, plus the first character of the inward.
     * This will then be used further on to cache the result for accurate address lookup.
     *
     * @param postcode the postcode.
     * @return the location data returned from OS plus a mapping to determine the admin
     *     district based on the child and parent custodian codes.
     */
    @Cacheable(
        cacheNames = CacheConfiguration.OSDATA_CACHE_NAME,
        key = "'T-' + #postcode.trim().replaceAll('\\s+', '').toUpperCase().replaceAll('..$', '')",
        sync = true
    )
    public OsLocationData getOsLonLatDistrictByPartial(String postcode) {
        return getOsLatLonDistrictLookup(
            toOutwardPlusSingleInwardDigit(
                validateAndFormatPostcode(postcode)));
    }

    /**
     * Checks the exact postcode against the reduced ONSPD exception data before using the standard cached OS
     * sector search. Exact ONSPD coordinates for large-user or terminated postcodes replace sector-level
     * coordinates while retaining any authority found by OS.
     *
     * @param postcode full postcode used by the nearest-location search
     * @return location data resolved from OS or the ONSPD exception data
     */
    public OsLocationData getOsLonLatDistrictWithPostcodeReferenceFallback(String postcode) {
        String formattedPostcode = validateAndFormatPostcode(postcode);
        Optional<OsAddressCoordinates> postcodeReferenceCoordinates =
            getPostcodeReferenceCoordinates(osServiceProvider.getObject().getPostcodeReference(formattedPostcode));
        try {
            OsLocationData osLocationData = osServiceProvider.getObject()
                .getOsLonLatDistrictByPartial(formattedPostcode);
            return postcodeReferenceCoordinates
                .map(coordinates -> OsLocationData.builder()
                    .authorityName(osLocationData.getAuthorityName())
                    .latitude(coordinates.getLatitude())
                    .longitude(coordinates.getLongitude())
                    .postcode(formattedPostcode)
                    .build())
                .orElse(osLocationData);
        } catch (InvalidPostcodeException | OsCustodianCodeNotMappedException exception) {
            return postcodeReferenceCoordinates
                .map(coordinates -> toPostcodeReferenceLocation(formattedPostcode, coordinates))
                .orElseThrow(() -> exception);
        }
    }

    private OsLocationData toPostcodeReferenceLocation(
        String postcode,
        OsAddressCoordinates coordinates
    ) {
        return OsLocationData.builder()
            .authorityName("")
            .latitude(coordinates.getLatitude())
            .longitude(coordinates.getLongitude())
            .postcode(postcode)
            .build();
    }

    /**
     * For the admin portal when we look up full addresses and want the OsData back
     * that contains the multiple lines and so forth.
     *
     * @param postcode the postcode.
     * @return the OsData containing all addresses for the provided postcode.
     */
    @Cacheable(
        cacheNames = CacheConfiguration.OSDATA_CACHE_NAME,
        key = "'F-' + #postcode.trim().replaceAll('\\s+', '').toUpperCase()",
        sync = true
    )
    public OsData getOsAddressByFullPostcode(String postcode) {
        return getOsAddressByFullPostcodeInternal(postcode);
    }

    /**
     * Fetches every page of DPA and LPI addresses for the admin picker. Including LPI
     * allows staff to select premises that do not have a Royal Mail DPA record.
     * Includes independent large-user and terminated flags from the postcode reference,
     * both false when no reference matches, even when no address options are returned.
     *
     * @param postcode full postcode to look up
     * @return all paged DPA and LPI results with title-cased address text for the admin picker
     */
    public OsData getOsAdminAddressByFullPostcode(String postcode) {
        return getOsAdminAddressByFullPostcodeInternal(postcode);
    }

    private OsData getOsAddressByFullPostcodeInternal(String postcode) {
        return getOsAddressData(validateAndFormatPostcode(postcode), false);
    }

    private OsData getOsAdminAddressByFullPostcodeInternal(String postcode) {
        String formattedPostcode = validateAndFormatPostcode(postcode);
        Optional<PostcodeReference> postcodeReference = osServiceProvider.getObject()
            .getPostcodeReference(formattedPostcode);
        if (postcodeReference.filter(PostcodeReference::isTerminated).isPresent()) {
            return buildAdminAddressData(Collections.emptyList(), 0, postcodeReference);
        }
        List<OsResult> combinedResults = new ArrayList<>();
        int offset = 0;

        for (int pageNumber = 0; pageNumber < MAX_ADMIN_PAGES; pageNumber++) {
            OsData page = getOsAdminAddressPage(formattedPostcode, offset);
            List<OsResult> pageResults = getPageResults(page);
            combinedResults.addAll(pageResults);
            int totalResults = getTotalResults(page, combinedResults.size());

            if (pageResults.isEmpty() || combinedResults.size() >= totalResults) {
                return completeAdminAddressLookup(
                    formattedPostcode,
                    postcodeReference,
                    combinedResults,
                    totalResults
                );
            }

            offset += pageResults.size();
        }

        throw new OsProcessException(
            "OS address lookup exceeded %s pages for postcode %s".formatted(MAX_ADMIN_PAGES, formattedPostcode)
        );
    }

    private List<OsResult> getPageResults(OsData page) {
        return page == null || page.getResults() == null
            ? Collections.emptyList()
            : page.getResults();
    }

    private int getTotalResults(OsData page, int retrievedResultCount) {
        return page != null
            && page.getHeader() != null
            && page.getHeader().getTotalresults() != null
            ? page.getHeader().getTotalresults()
            : retrievedResultCount;
    }

    private OsData completeAdminAddressLookup(
        String formattedPostcode,
        Optional<PostcodeReference> postcodeReference,
        List<OsResult> combinedResults,
        int totalResults
    ) {
        if (combinedResults.isEmpty()) {
            if (getPostcodeReferenceCoordinates(postcodeReference).isPresent()) {
                return buildAdminAddressData(Collections.emptyList(), 0, postcodeReference);
            }
            if (getExactNamesPostcode(formattedPostcode).isPresent()) {
                OsData data = buildAdminAddressData(Collections.emptyList(), 0, postcodeReference);
                data.getPostcodeMetadata().setManualEntryRequired(true);
                return data;
            }
            throw new InvalidPostcodeException(
                "No address results returned from OS for postcode %s".formatted(formattedPostcode)
            );
        }

        combinedResults.forEach(OsAddressFormatter::format);
        return buildAdminAddressData(combinedResults, totalResults, postcodeReference);
    }

    private OsData buildAdminAddressData(
        List<OsResult> results,
        int totalResults,
        Optional<PostcodeReference> postcodeReference
    ) {
        return OsData.builder()
            .header(buildCombinedHeader(totalResults))
            .results(results)
            .postcodeMetadata(OsPostcodeMetadata.builder()
                .largeUser(postcodeReference.map(PostcodeReference::isLargeUser).orElse(false))
                .terminated(postcodeReference.map(PostcodeReference::isTerminated).orElse(false))
                .build())
            .build();
    }

    /**
     * Resolves coordinates for the address selected in the admin picker. The identifiers
     * posted by the browser are checked against OS again before any coordinates are used.
     * Manually entered addresses use the first OS DPA when available, falling back to ONSPD coordinates for a
     * current large-user postcode. A terminated postcode is accepted only for manual entry and uses its historical
     * ONSPD coordinates when available. Other recognised postcodes use OS Names and a nearby Places result,
     * falling back to postcode-sector coordinates when no usable nearby address is returned.
     *
     * @param postcode postcode on the address being saved
     * @param dataset selected OS dataset, if an option was selected
     * @param uprn selected OS UPRN, if an option was selected
     * @param lpiKey selected LPI key, when applicable
     * @return usable OS coordinates, or empty when no address option has usable coordinates
     */
    public Optional<OsAddressCoordinates> getOsAdminAddressCoordinates(
        String postcode,
        String dataset,
        String uprn,
        String lpiKey
    ) {
        String formattedPostcode = validateAndFormatPostcode(postcode);
        Optional<PostcodeReference> postcodeReference = osServiceProvider.getObject()
            .getPostcodeReference(formattedPostcode);
        boolean hasSelectionData = StringUtils.hasText(dataset)
            || StringUtils.hasText(uprn)
            || StringUtils.hasText(lpiKey);
        if (hasSelectionData) {
            postcodeReference
                .filter(PostcodeReference::isTerminated)
                .ifPresent(reference -> {
                    throw new InvalidPostcodeException(
                        "Postcode %s was terminated in %s and requires manual address entry"
                            .formatted(formattedPostcode, reference.getTerminatedYearMonth())
                    );
                });
            if (!StringUtils.hasText(dataset) || !StringUtils.hasText(uprn)) {
                throw new IllegalArgumentException("Selected OS address must include both dataset and UPRN");
            }

            OsData osData = osServiceProvider.getObject().getOsAdminAddressByFullPostcode(formattedPostcode);
            List<OsResult> results = osData.getResults() == null ? Collections.emptyList() : osData.getResults();
            String normalisedDataset = dataset.trim().toUpperCase(Locale.ROOT);
            return switch (normalisedDataset) {
                case "DPA" -> {
                    OsDpa selectedDpa = results.stream()
                        .map(OsResult::getDpa)
                        .filter(Objects::nonNull)
                        .filter(dpa -> uprn.equals(dpa.getUprn()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                            "Selected OS address is no longer available for postcode %s".formatted(postcode)
                        ));
                    yield toCoordinates(selectedDpa.getLat(), selectedDpa.getLng());
                }
                case "LPI" -> {
                    OsLpi selectedLpi = results.stream()
                        .map(OsResult::getLpi)
                        .filter(Objects::nonNull)
                        .filter(lpi -> uprn.equals(lpi.getUprn()))
                        .filter(lpi -> !StringUtils.hasText(lpiKey) || lpiKey.equals(lpi.getLpiKey()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                            "Selected OS address is no longer available for postcode %s".formatted(postcode)
                        ));
                    yield toCoordinates(selectedLpi.getLat(), selectedLpi.getLng());
                }
                default -> throw new IllegalArgumentException("Unsupported OS address dataset: " + dataset);
            };
        }

        Optional<PostcodeReference> terminatedReference = postcodeReference
            .filter(PostcodeReference::isTerminated);
        if (terminatedReference.isPresent()) {
            PostcodeReference reference = terminatedReference.get();
            return reference.isCoordinatesAvailable()
                ? toCoordinates(reference.getLatitude(), reference.getLongitude())
                : Optional.empty();
        }

        Optional<OsAddressCoordinates> osCoordinates;
        try {
            OsDpa firstDpa = osServiceProvider.getObject()
                .getOsAddressByFullPostcode(formattedPostcode).getResults().getFirst().getDpa();
            osCoordinates = firstDpa == null
                ? Optional.empty()
                : toCoordinates(firstDpa.getLat(), firstDpa.getLng());
        } catch (InvalidPostcodeException exception) {
            Optional<OsAddressCoordinates> fallbackCoordinates = getPostcodeReferenceCoordinates(postcodeReference)
                .or(() -> getNamesAddressCoordinates(formattedPostcode));
            if (fallbackCoordinates.isPresent()) {
                return fallbackCoordinates;
            }
            throw exception;
        }
        return osCoordinates.or(() -> getPostcodeReferenceCoordinates(postcodeReference))
            .or(() -> getNamesAddressCoordinates(formattedPostcode));
    }

    /**
     * Names uses fuzzy matching, so only an exact postcode result can authorise manual entry.
     * Geometry is in British National Grid metres, not latitude/longitude.
     */
    private Optional<OsNamesData.Entry> getExactNamesPostcode(String postcode) {
        OsNamesData data;
        try {
            data = osFeignClient.getOsNamesPostcodeData(postcode, "LOCAL_TYPE:Postcode");
        } catch (FeignException exception) {
            throw new OsProcessException("Error calling OS Names: " + sanitiseOsException(exception));
        }
        if (data == null || data.results() == null) {
            return Optional.empty();
        }
        String compactPostcode = postcode.replace(" ", "");
        return data.results().stream()
            .filter(Objects::nonNull)
            .map(OsNamesData.Result::entry)
            .filter(Objects::nonNull)
            .filter(entry -> "Postcode".equals(entry.localType()))
            .filter(entry -> entry.name() != null
                && compactPostcode.equalsIgnoreCase(entry.name().replaceAll("\\s+", "")))
            .filter(entry -> entry.x() != null && entry.y() != null
                && Double.isFinite(entry.x()) && Double.isFinite(entry.y()))
            .findFirst();
    }

    private Optional<OsAddressCoordinates> getNamesAddressCoordinates(String postcode) {
        Optional<OsNamesData.Entry> namesEntry = getExactNamesPostcode(postcode);
        if (namesEntry.isEmpty()) {
            return Optional.empty();
        }

        Optional<OsAddressCoordinates> nearbyCoordinates = getFirstCoordinates(getOsRadiusData(namesEntry.get()));
        if (nearbyCoordinates.isPresent()) {
            return nearbyCoordinates;
        }

        String sector = toOutwardPlusSingleInwardDigit(postcode);
        log.warn("No usable OS radius result for recognised postcode {}; using sector {}", postcode, sector);
        return getFirstCoordinates(getOsAddressData(sector, true));
    }

    private OsData getOsRadiusData(OsNamesData.Entry entry) {
        try {
            return osFeignClient.getOsRadiusData(
                entry.x() + "," + entry.y(), ADMIN_RADIUS_METRES, ADMIN_DATASETS, ADMIN_LANGUAGE, 1, "BNG"
            );
        } catch (FeignException exception) {
            throw new OsProcessException("Error calling OS Places radius: " + sanitiseOsException(exception));
        }
    }

    private Optional<OsAddressCoordinates> getFirstCoordinates(OsData data) {
        return getPageResults(data).stream()
            .filter(Objects::nonNull)
            .map(this::getResultCoordinates)
            .flatMap(Optional::stream)
            .findFirst();
    }

    private Optional<OsAddressCoordinates> getResultCoordinates(OsResult result) {
        Optional<OsAddressCoordinates> dpaCoordinates = result.getDpa() == null
            ? Optional.empty()
            : toCoordinates(result.getDpa().getLat(), result.getDpa().getLng());
        return dpaCoordinates.or(() -> result.getLpi() == null
            ? Optional.empty()
            : toCoordinates(result.getLpi().getLat(), result.getLpi().getLng()));
    }

    /**
     * Looks up an exceptional postcode without using the local application cache. The reference import is shared
     * by every replica, so reading the indexed table avoids one replica retaining stale status or coordinates after
     * another replica performs an import.
     *
     * @param postcode full postcode to find in the reduced ONSPD reference table
     * @return the large-user or terminated postcode entry, when present
     */
    public Optional<PostcodeReference> getPostcodeReference(String postcode) {
        return postcodeReferenceRepository.findById(validateAndFormatPostcode(postcode));
    }

    /**
     * Resolves coordinates for postcode-only public searches. A full-postcode OS result remains authoritative when
     * available; ONSPD coordinates are used for a large-user or terminated postcode that OS cannot resolve.
     *
     * @param postcode full postcode used by the nearest-court search
     * @return coordinates resolved from OS or the ONSPD exception data
     */
    public OsAddressCoordinates getOsAddressCoordinatesWithPostcodeReferenceFallback(String postcode) {
        String formattedPostcode = validateAndFormatPostcode(postcode);
        Optional<PostcodeReference> postcodeReference = osServiceProvider.getObject()
            .getPostcodeReference(formattedPostcode);
        try {
            OsDpa firstDpa = osServiceProvider.getObject()
                .getOsAddressByFullPostcode(formattedPostcode).getResults().getFirst().getDpa();
            if (firstDpa != null) {
                Optional<OsAddressCoordinates> osCoordinates = toCoordinates(firstDpa.getLat(), firstDpa.getLng());
                if (osCoordinates.isPresent()) {
                    return osCoordinates.get();
                }
            }
            throw new InvalidPostcodeException(
                "No usable OS coordinates returned for postcode %s".formatted(formattedPostcode)
            );
        } catch (InvalidPostcodeException exception) {
            return getPostcodeReferenceCoordinates(postcodeReference).orElseThrow(() -> exception);
        }
    }

    private Optional<OsAddressCoordinates> getPostcodeReferenceCoordinates(
        Optional<PostcodeReference> postcodeReference
    ) {
        if (postcodeReference.isEmpty()) {
            return Optional.empty();
        }

        PostcodeReference reference = postcodeReference.get();
        return (reference.isLargeUser() || reference.isTerminated()) && reference.isCoordinatesAvailable()
            ? toCoordinates(reference.getLatitude(), reference.getLongitude())
            : Optional.empty();
    }

    /**
     * Method to determine if a postcode is valid. Will return an error if it does not match
     * the regex provided.
     *
     * @param postcode the postcode.
     * @return a boolean determining if the postcode is valid.
     */
    public boolean isValidOsPostcode(String postcode) {
        return postcode != null && POSTCODE_PATTERN.matcher(postcode.toUpperCase(Locale.ROOT)).matches();
    }

    /**
     * For the frontend specific logic. Take in a postcode, get the outward + the first
     * letter of the inward, then retrieve the lat/lon/district we need based on
     * the pairing between the custodian code and parent local authority.
     *
     * @param postcode the postcode.
     * @return a data object containing lat, lon, postcode and district.
     */
    private OsLocationData getOsLatLonDistrictLookup(String postcode) {
        OsData osData = getOsAddressData(postcode, true);
        List<Integer> codes = getCustodianCodes(osData);

        if (codes.isEmpty()) {
            throw new OsProcessException(
                "No LOCAL_CUSTODIAN_CODE values returned from OS for postcode %s"
                    .formatted(postcode)
            );
        }

        // Full postcode lookup requires lat/lon/district return
        // For court lookup, the first court will likely suffice for a lookup
        return OsLocationData.builder()
            .authorityName(areCustodianCodesTheSame(codes)
                               ? getAuthorityForSingleCode(codes.getFirst())
                               : getAuthorityForMultipleCodes(codes))
            .latitude(osData.getResults().getFirst().getDpa().getLat())
            .longitude(osData.getResults().getFirst().getDpa().getLng())
            .postcode(postcode)
            .build();
    }

    /**
     * Retrieve address data from OS based on the provided postcode.
     *
     * @param postcode the postcode.
     * @param maxResultsRequired if we require a maxresults param.
     * @return the OsData object containing address information.
     */
    private OsData getOsAddressData(String postcode, boolean maxResultsRequired) {
        try {
            OsData osData = maxResultsRequired
                ? osFeignClient.getOsPostcodeDataWithMaxResultsLimit(postcode.trim(), 1)
                : osFeignClient.getOsPostcodeData(postcode.trim());

            if (osData == null || osData.getResults() == null || osData.getResults().isEmpty()) {
                throw new InvalidPostcodeException(
                    "No address results returned from OS for postcode %s".formatted(postcode)
                );
            }

            return osData;
        } catch (FeignException e) {
            String safeExceptionDetails = sanitiseOsException(e);
            if (e.status() >= 400 && e.status() < 500) {
                throw new InvalidPostcodeException(
                    "OS rejected postcode %s with status %s, %s"
                        .formatted(postcode, e.status(), safeExceptionDetails)
                );
            }

            throw new OsProcessException(
                "Error calling Ordnance Survey for postcode %s, %s"
                    .formatted(postcode, safeExceptionDetails)
            );
        }
    }

    /**
     * Calls a single page of the combined admin lookup and keeps OS errors free of API keys.
     *
     * @param postcode formatted postcode to search for
     * @param offset first record to return
     * @return one page of OS address records
     */
    private OsData getOsAdminAddressPage(String postcode, int offset) {
        try {
            return osFeignClient.getOsAdminPostcodeData(
                postcode.trim(),
                ADMIN_DATASETS,
                ADMIN_LANGUAGE,
                ADMIN_PAGE_SIZE,
                offset
            );
        } catch (FeignException e) {
            String safeExceptionDetails = sanitiseOsException(e);
            if (e.status() >= 400 && e.status() < 500) {
                throw new InvalidPostcodeException(
                    "OS rejected postcode %s with status %s, %s"
                        .formatted(postcode, e.status(), safeExceptionDetails)
                );
            }

            throw new OsProcessException(
                "Error calling Ordnance Survey for postcode %s, %s"
                    .formatted(postcode, safeExceptionDetails)
            );
        }
    }

    private OsHeader buildCombinedHeader(int totalResults) {
        return OsHeader.builder()
            .dataset(ADMIN_DATASETS)
            .totalresults(totalResults)
            .maxresults(ADMIN_PAGE_SIZE)
            .offset(0)
            .build();
    }

    /**
     * Accepts only a complete, finite coordinate pair within valid latitude and longitude ranges.
     *
     * @param latitude latitude supplied by OS
     * @param longitude longitude supplied by OS
     * @return the coordinate pair, or empty when it cannot safely be stored
     */
    private Optional<OsAddressCoordinates> toCoordinates(Double latitude, Double longitude) {
        if (latitude == null
            || longitude == null
            || !Double.isFinite(latitude)
            || !Double.isFinite(longitude)
            || latitude < -90
            || latitude > 90
            || longitude < -180
            || longitude > 180) {
            return Optional.empty();
        }

        return Optional.of(new OsAddressCoordinates(latitude, longitude));
    }

    private String sanitiseOsException(FeignException exception) {
        return OS_API_KEY_QUERY_PARAMETER_PATTERN
            .matcher(exception.toString())
            .replaceAll("$1[REDACTED]");
    }

    /**
     * Determine the custodian codes based on the OS data returned.
     *
     * @param osData the os data
     * @return a list of custodian codes
     */
    private List<Integer> getCustodianCodes(OsData osData) {
        return osData.getResults()
            .stream()
            .map(OsResult::getDpa)
            .filter(Objects::nonNull)
            .map(OsDpa::getLocalCustodianCode)
            .filter(Objects::nonNull)
            .toList();
    }

    /**
     * Determine if the custodian codes are all the same or not.
     *
     * @param codes the custodian codes
     * @return a boolean determining custodian codes are identical
     */
    private boolean areCustodianCodesTheSame(List<Integer> codes) {
        return codes != null
            && !codes.isEmpty()
            && codes.stream().distinct().count() == 1;
    }

    /**
     * Where we have multiple codes, determine if there are different admin
     * districts between each. If there is, then we return an error. Note that
     * this will be an unlikely edge case.
     *
     * @param codes the custodian codes
     * @return the admin district shared between different codes
     */
    private String getAuthorityForMultipleCodes(List<Integer> codes) {
        List<String> authorities = codes.stream()
            .map(this::getAuthorityForSingleCode)
            .toList();

        if (!allAuthoritiesMatch(authorities)) {
            throw new OsProcessException(
                "%s resolve to different local authorities: %s".formatted(codes, authorities)
            );
        }

        return authorities.getFirst();
    }

    /**
     * Where we need to look up the authority for a single code, provide
     * a lookup based on our mapping from the GDS dataset.
     *
     * @param code the custodian code.
     * @return the authority.
     */
    private String getAuthorityForSingleCode(Integer code) {
        return localAuthorityTypeRepository
            .findParentOrChildNameByCustodianCode(code)
            .orElseThrow(() -> new OsCustodianCodeNotMappedException(
                "No authority found for custodian code %s".formatted(code)))
            .getName();
    }

    /**
     * Determine if all authorities match; used for where we have multiple
     * custodian codes for a list of addresses.
     *
     * @param authorities the authorities.
     * @return if they match or not.
     */
    private boolean allAuthoritiesMatch(List<String> authorities) {
        return authorities.stream()
            .distinct()
            .limit(2) // Two different means we already have an edge case
            .count() <= 1;
    }

    /**
     * We need to get the partial for a postcode. I.e. OX14 4 or SL6 8.
     * This is for accurate postcode lookup for when we cache requests
     *
     * @param postcode the postcode
     * @return the formatted postcode; outward plus first number of inward
     */
    private String validateAndFormatPostcode(String postcode) {
        if (postcode == null) {
            throw new InvalidPostcodeException("Postcode cannot be null");
        }

        Matcher m = POSTCODE_PATTERN.matcher(postcode.toUpperCase());
        if (!m.matches()) {
            throw new InvalidPostcodeException("Invalid postcode format: %s".formatted(postcode));
        }

        return m.group(2) == null
            ? m.group(1)
            : m.group(1) + " " + m.group(2);
    }

    /**
     * For the frontend lookup primarily so if we search, we can do a partial
     * lookup on OS based on the outward plus the first number of the inward.
     *
     * @param postcode the postcode formatted
     * @return the outward plus the first number of the inward
     */
    private String toOutwardPlusSingleInwardDigit(String postcode) {
        int spaceIndex = postcode.indexOf(' ');

        // If there is no inward, return outward only
        if (spaceIndex == -1) {
            return postcode;
        }

        return postcode.substring(0, spaceIndex)
            + " " + postcode.charAt(spaceIndex + 1);
    }
}
