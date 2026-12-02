package uk.gov.hmcts.reform.fact.data.api.os;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class OsNamesDataTest {

    @Test
    void shouldReadNamesGazetteerGeometryAndIgnoreUnneededFields() {
        OsNamesData data = JsonMapper.builder().build().readValue("""
            {"header":{"totalresults":1},"results":[{"GAZETTEER_ENTRY":{
              "ID":"EH24HH","NAME1":"EH2 4HH","LOCAL_TYPE":"Postcode",
              "GEOMETRY_X":324847,"GEOMETRY_Y":673842,"COUNTRY":"Scotland"
            }}]}
            """, OsNamesData.class);

        assertThat(data.results()).hasSize(1);
        assertThat(data.results().getFirst().entry()).isEqualTo(
            new OsNamesData.Entry("EH2 4HH", "Postcode", 324847.0, 673842.0)
        );
    }
}
