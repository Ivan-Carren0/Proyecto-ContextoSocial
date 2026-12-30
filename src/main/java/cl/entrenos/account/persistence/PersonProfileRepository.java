package cl.entrenos.account.persistence;

import cl.entrenos.account.domain.PersonProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PersonProfileRepository extends JpaRepository<PersonProfile, UUID> {
}
