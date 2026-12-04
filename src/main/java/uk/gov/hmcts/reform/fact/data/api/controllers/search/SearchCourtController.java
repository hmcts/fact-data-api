package uk.gov.hmcts.reform.fact.data.api.controllers.search;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import uk.gov.hmcts.reform.fact.data.api.dto.AllLocation;
import uk.gov.hmcts.reform.fact.data.api.dto.CourtWithDistance;
import uk.gov.hmcts.reform.fact.data.api.entities.types.SearchAction;
import uk.gov.hmcts.reform.fact.data.api.security.SecuredFactRestController;
import uk.gov.hmcts.reform.fact.data.api.services.AllLocationService;
import uk.gov.hmcts.reform.fact.data.api.services.search.SearchCourtService;
import uk.gov.hmcts.reform.fact.data.api.validation.annotations.ValidPostcode;

import java.util.List;

import static uk.gov.hmcts.reform.fact.data.api.utils.LogBuilder.writeLog;

@Slf4j
@SecuredFactRestController(
    name = "Search Court",
    description = "Operations related to searching courts and service centres"
)
@RequestMapping("/search/courts")
@RequiredArgsConstructor
public class SearchCourtController {

    private static final String SINGLE_LETTER_REGEX = "^[A-Za-z]$";
    private final SearchCourtService searchCourtService;
    private final AllLocationService allLocationService;

    @GetMapping("/v1/postcode")
    @PreAuthorize("@authService.canView() || @authService.isPrl() || @authService.isC100() || @authService.isCmc()")
    @Tag(name = "apim")
    @Operation(
        summary = "Search courts by postcode, plus optional fields based on various business rules.",
        description = "Retrieve courts based on postcode, service area and action."
    )
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Successfully retrieved court(s) based on provided postcode."),
        @ApiResponse(responseCode = "400", description = "Postcode is missing or is not valid."),
        @ApiResponse(responseCode = "404", description = "Information not found. "
            + "For example, service area provided but not valid."),
        @ApiResponse(responseCode = "500", description = "OS returned an error when attempting to "
            + "retrieve information about the provided postcode.")
    })
    public ResponseEntity<List<CourtWithDistance>> getCourtsByPostcode(
        @Parameter(description = "Postcode")
        @ValidPostcode
        @NotBlank
        @RequestParam(value = "postcode")
        final String postcode,

        @Parameter(description = "Service area name")
        @RequestParam(value = "serviceArea", required = false)
        final String serviceArea,

        @Parameter(description = "Action to perform")
        @RequestParam(value = "action", required = false)
        final SearchAction action,

        @Parameter(description = "Maximum number of results (default 10)")
        @RequestParam(value = "limit", required = false, defaultValue = "10")
        @Min(1)
        @Max(50)
        final Integer limit) {
        log.debug(writeLog(
            "Court postcode search",
            "hasServiceArea=" + (serviceArea != null && !serviceArea.isBlank()),
            "action=" + action,
            "limit=" + limit,
            "postcodeLength=" + (postcode == null ? 0 : postcode.length())
        ));
        return ResponseEntity.ok(
            searchCourtService.getCourtsBySearchParameters(postcode, serviceArea, action, limit));
    }

    @GetMapping("/v1/prefix")
    @Operation(
        summary = "Search courts and service centres by prefix.",
        description = "Retrieve courts and service centres based on a provided prefix."
    )
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Successfully retrieved locations by prefix."),
        @ApiResponse(responseCode = "400", description = "Prefix is missing or is not valid.")
    })
    public ResponseEntity<List<AllLocation>> getCourtsByPrefix(
        @RequestParam("prefix")
        @Pattern(
            regexp = SINGLE_LETTER_REGEX,
            message = "Prefix must be exactly one alphabetic letter"
        )
        final String prefix
    ) {
        return ResponseEntity.ok(allLocationService.getOpenLocationsByPrefix(prefix));
    }

    @GetMapping("/v1/name")
    @PreAuthorize("@authService.canView() || @authService.isCmc()")
    @Tag(name = "apim")
    @Operation(
        summary = "Search courts and service centres by name or address.",
        description = "Retrieve open courts and service centres matching a provided name or address query."
    )
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Successfully retrieved locations matching the query."),
        @ApiResponse(responseCode = "400", description = "Query is missing or invalid.")
    })
    public ResponseEntity<List<AllLocation>> getCourtsByQuery(
        @Parameter(description = "Query string used to search for courts and service centres")
        @NotBlank(message = "q must not be blank")
        @Size(min = 3, message = "q must be at least 3 characters in length")
        @RequestParam(value = "q")
        final String query
    ) {
        return ResponseEntity.ok(allLocationService.searchOpenLocationsByNameOrAddress(query));
    }
}
