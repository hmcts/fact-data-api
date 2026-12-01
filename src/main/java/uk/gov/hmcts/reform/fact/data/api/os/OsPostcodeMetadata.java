package uk.gov.hmcts.reform.fact.data.api.os;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OsPostcodeMetadata {
    private boolean largeUser;
    private boolean terminated;

    /**
     * Indicates an exact OS Names match with usable geometry after Places and ONSPD fallback failed.
     * Named for the required admin action, not small-user classification: Names does not supply user type,
     * and ordinary small-user postcodes can have Places addresses. Large-user and terminated flags may
     * independently require manual entry even when this flag is false.
     */
    private boolean manualEntryRequired;
}
