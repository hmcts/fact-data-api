package uk.gov.hmcts.reform.fact.data.api.os;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OsNamesData(List<Result> results) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Result(@JsonProperty("GAZETTEER_ENTRY") Entry entry) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(
        @JsonProperty("NAME1") String name,
        @JsonProperty("LOCAL_TYPE") String localType,
        @JsonProperty("GEOMETRY_X") Double x,
        @JsonProperty("GEOMETRY_Y") Double y
    ) { }
}
