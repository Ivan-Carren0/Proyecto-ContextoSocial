package cl.entrenos.emergency.service;

import cl.entrenos.emergency.domain.EmergencyAlert;
import cl.entrenos.emergency.domain.EmergencyAlertDelivery;
import cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus;
import cl.entrenos.emergency.domain.EmergencyAlertStatus;
import cl.entrenos.emergency.persistence.EmergencyAlertDeliveryRepository;
import cl.entrenos.emergency.persistence.EmergencyAlertRepository;
import cl.entrenos.trust.domain.TrustPermissionCategory;
import cl.entrenos.trust.domain.TrustRelationship;
import cl.entrenos.trust.persistence.TrustRelationshipRepository;
import cl.entrenos.trust.service.TrustAccessPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class EmergencyAlertDeliveryTransactions {
    private final EmergencyAlertRepository alertRepository;
    private final EmergencyAlertDeliveryRepository deliveryRepository;
    private final TrustRelationshipRepository relationshipRepository;
    private final TrustAccessPolicy accessPolicy;

    public EmergencyAlertDeliveryTransactions(EmergencyAlertRepository alertRepository,
                                              EmergencyAlertDeliveryRepository deliveryRepository,
                                              TrustRelationshipRepository relationshipRepository,
                                              TrustAccessPolicy accessPolicy) {
        this.alertRepository = alertRepository;
        this.deliveryRepository = deliveryRepository;
        this.relationshipRepository = relationshipRepository;
        this.accessPolicy = accessPolicy;
    }

    @Transactional
    public Optional<ClaimedNotice> claimOne(UUID deliveryId, OffsetDateTime now) {
        UUID relationshipId = deliveryRepository.findRelationshipId(deliveryId).orElse(null);
        if (relationshipId == null) return Optional.empty();
        TrustRelationship relationship = relationshipRepository.findByIdForUpdate(relationshipId).orElse(null);
        UUID alertId = deliveryRepository.findAlertId(deliveryId).orElse(null);
        if (relationship == null || alertId == null) return Optional.empty();
        EmergencyAlert alert = alertRepository.findByIdForUpdate(alertId).orElse(null);
        EmergencyAlertDelivery delivery = deliveryRepository.findByIdForUpdate(deliveryId).orElse(null);
        if (alert == null || delivery == null) return Optional.empty();

        if (alert.reconcileDeadline(now)) {
            alertRepository.saveAndFlush(alert);
        }

        boolean currentPermission = relationship.getOwner().getId().equals(alert.getOwner().getId())
                && relationship.getTrustedPerson().getId().equals(delivery.getRecipient().getId())
                && accessPolicy.isEligiblePerson(relationship.getOwner())
                && accessPolicy.isEligiblePerson(relationship.getTrustedPerson())
                && relationship.hasPermission(TrustPermissionCategory.EMERGENCY_ALERTS);
        if (alert.getState() == EmergencyAlertStatus.CANCELLED
                || alert.getState() == EmergencyAlertStatus.RESPONDED
                || alert.getState() == EmergencyAlertStatus.NO_RESPONSE
                || !currentPermission) {
            delivery.cancelIfNotClaimed();
            delivery.cancelExpiredClaim(now);
            deliveryRepository.saveAndFlush(delivery);
            refreshCallsIfNoRecipient(alert, now);
            return Optional.empty();
        }

        UUID token = UUID.randomUUID();
        if (!delivery.claim(token, now)) {
            deliveryRepository.saveAndFlush(delivery);
            return Optional.empty();
        }
        deliveryRepository.saveAndFlush(delivery);
        return Optional.of(new ClaimedNotice(delivery.getId(), alert.getId(), token,
                delivery.getRecipient().getEmailNormalized()));
    }

    @Transactional
    public void markSent(UUID deliveryId, UUID leaseToken, OffsetDateTime now) {
        lockDispatchRows(deliveryId).ifPresent(rows -> {
            if (rows.delivery().markSent(leaseToken, now)) {
                rows.alert().markNoticeSent();
                alertRepository.saveAndFlush(rows.alert());
                deliveryRepository.saveAndFlush(rows.delivery());
            }
        });
    }

    @Transactional
    public void scheduleRetry(UUID deliveryId, UUID leaseToken, OffsetDateTime now) {
        lockDispatchRows(deliveryId).ifPresent(rows -> {
            if (rows.delivery().scheduleRetry(leaseToken, now)) {
                deliveryRepository.saveAndFlush(rows.delivery());
                refreshCallsIfNoRecipient(rows.alert(), now);
            }
        });
    }

    @Transactional
    public void cancelUndispatchedForRelationship(UUID relationshipId, OffsetDateTime now) {
        List<EmergencyAlertDelivery> deliveries = deliveryRepository.findAllByRelationship_Id(relationshipId);
        List<UUID> alertIds = deliveries.stream().map(delivery -> delivery.getAlert().getId()).distinct().toList();
        deliveries.forEach(EmergencyAlertDelivery::cancelIfNotClaimed);
        deliveryRepository.saveAllAndFlush(deliveries);
        for (UUID alertId : alertIds) {
            alertRepository.findByIdForUpdate(alertId)
                    .ifPresent(alert -> refreshCallsIfNoRecipient(alert, now));
        }
    }

    @Transactional
    public void cancelPendingForAlert(UUID alertId) {
        deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId)
                .forEach(delivery -> {
                    delivery.cancelIfNotClaimed();
                    deliveryRepository.save(delivery);
                });
        deliveryRepository.flush();
    }

    @Transactional
    public void reconcileDeadline(UUID alertId, OffsetDateTime now) {
        alertRepository.findByIdForUpdate(alertId).ifPresent(alert -> {
            if (alert.reconcileDeadline(now)) alertRepository.saveAndFlush(alert);
        });
    }

    @Transactional
    public int reconcileDueDeadlines(OffsetDateTime now, int limit) {
        List<UUID> ids = alertRepository.findDueForEscalation(
                List.of(EmergencyAlertStatus.CREATED, EmergencyAlertStatus.SENT), now,
                org.springframework.data.domain.PageRequest.of(0, limit));
        int changed = 0;
        for (UUID id : ids) {
            EmergencyAlert alert = alertRepository.findByIdForUpdate(id).orElse(null);
            if (alert != null && alert.reconcileDeadline(now)) {
                alertRepository.saveAndFlush(alert);
                changed++;
            }
        }
        return changed;
    }

    private Optional<LockedRows> lockDispatchRows(UUID deliveryId) {
        UUID relationshipId = deliveryRepository.findRelationshipId(deliveryId).orElse(null);
        UUID alertId = deliveryRepository.findAlertId(deliveryId).orElse(null);
        if (relationshipId == null || alertId == null) return Optional.empty();
        relationshipRepository.findByIdForUpdate(relationshipId);
        EmergencyAlert alert = alertRepository.findByIdForUpdate(alertId).orElse(null);
        EmergencyAlertDelivery delivery = deliveryRepository.findByIdForUpdate(deliveryId).orElse(null);
        return alert == null || delivery == null
                ? Optional.empty() : Optional.of(new LockedRows(alert, delivery));
    }

    private void refreshCallsIfNoRecipient(EmergencyAlert alert, OffsetDateTime now) {
        if (alert.getState() == EmergencyAlertStatus.CANCELLED
                || alert.getState() == EmergencyAlertStatus.RESPONDED) return;
        boolean hasEligibleRecipient = deliveryRepository.findAllByAlert_IdOrderByIdAsc(alert.getId())
                .stream()
                .filter(delivery -> delivery.getStatus() != EmergencyAlertDeliveryStatus.CANCELLED
                        && delivery.getStatus() != EmergencyAlertDeliveryStatus.FAILED)
                .anyMatch(delivery -> {
                    TrustRelationship relationship = delivery.getRelationship();
                    return relationship.hasPermission(TrustPermissionCategory.EMERGENCY_ALERTS)
                            && relationship.getOwner().getId().equals(alert.getOwner().getId())
                            && relationship.getTrustedPerson().getId().equals(delivery.getRecipient().getId())
                            && accessPolicy.isEligiblePerson(relationship.getOwner())
                            && accessPolicy.isEligiblePerson(relationship.getTrustedPerson());
                });
        if (!hasEligibleRecipient && alert.makeCallsAvailableImmediately(now)) {
            alertRepository.saveAndFlush(alert);
        }
    }

    public record ClaimedNotice(UUID id, UUID alertId, UUID leaseToken, String recipientEmail) {
        @Override public String toString() { return "ClaimedNotice[redacted]"; }
    }

    private record LockedRows(EmergencyAlert alert, EmergencyAlertDelivery delivery) { }
}
