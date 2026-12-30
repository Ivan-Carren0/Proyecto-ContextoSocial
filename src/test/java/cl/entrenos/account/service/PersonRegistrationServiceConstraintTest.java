package cl.entrenos.account.service;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class PersonRegistrationServiceConstraintTest {

    @Test
    void recognizesTheNamedNormalizedEmailUniqueConstraint() {
        DataIntegrityViolationException failure = integrityViolation(
                "UQ_ACCOUNT_EMAIL_NORMALIZED", "23505");

        assertThat(PersonRegistrationService.isEmailUniqueConstraintViolation(failure)).isTrue();
    }

    @Test
    void recognizesTheDatabaseIndexNameForTheEmailConstraint() {
        DataIntegrityViolationException failure = integrityViolation(
                "PUBLIC.UQ_ACCOUNT_EMAIL_NORMALIZED_INDEX_4", "23505");

        assertThat(PersonRegistrationService.isEmailUniqueConstraintViolation(failure)).isTrue();
    }

    @Test
    void recognizesTheH2IndexNameObservedDuringConcurrentRegistration() {
        DataIntegrityViolationException failure = integrityViolation(
                "PUBLIC.UQ_ACCOUNT_EMAIL_NORMALIZED_INDEX_B", "23505");

        assertThat(PersonRegistrationService.isEmailUniqueConstraintViolation(failure)).isTrue();
    }

    @Test
    void doesNotTreatOtherDatabaseConstraintsAsDuplicateEmail() {
        DataIntegrityViolationException failure = integrityViolation(
                "CK_PERSON_PROFILE_BIRTH_YEAR", "23514");

        assertThat(PersonRegistrationService.isEmailUniqueConstraintViolation(failure)).isFalse();
    }

    @Test
    void doesNotMatchAnotherConstraintWhoseNameContainsTheEmailConstraint() {
        DataIntegrityViolationException failure = integrityViolation(
                "UQ_ACCOUNT_EMAIL_NORMALIZED_BACKUP", "23505");

        assertThat(PersonRegistrationService.isEmailUniqueConstraintViolation(failure)).isFalse();
    }

    private static DataIntegrityViolationException integrityViolation(String constraintName, String sqlState) {
        SQLException sqlException = new SQLException("Database constraint violation", sqlState);
        ConstraintViolationException hibernateException = new ConstraintViolationException(
                "Database constraint violation", sqlException, constraintName);
        return new DataIntegrityViolationException("Database constraint violation", hibernateException);
    }
}
