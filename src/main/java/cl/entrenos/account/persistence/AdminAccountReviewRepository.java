package cl.entrenos.account.persistence;

import cl.entrenos.account.domain.AdminAccountReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AdminAccountReviewRepository extends JpaRepository<AdminAccountReview, UUID> {
}
