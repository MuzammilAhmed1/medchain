package com.medchain.notification;

import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.events.SseService;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private SseService sseService;

    @InjectMocks
    private NotificationService notificationService;

    @Test
    void notifyWithDedupIncrementsExistingActiveAlertWithoutCreatingDuplicates() {
        Organization org = Organization.builder().id(UUID.randomUUID()).name("Apex Pharma").type(OrgType.MANUFACTURER).build();
        Notification existing = Notification.builder()
                .id(UUID.randomUUID())
                .title("Cold-Chain Excursion")
                .message("Temp 10C")
                .notificationType(Notification.NotificationType.COLD_CHAIN_ALERT)
                .severity("MEDIUM")
                .category("COLD_CHAIN")
                .status("ACTIVE")
                .dedupKey("COLD_CHAIN:MC-2026-00001:TEMPERATURE_BREACH")
                .occurrenceCount(1)
                .lastOccurredAt(Instant.now().minusSeconds(60))
                .organization(org)
                .build();

        when(notificationRepository.findFirstByDedupKeyAndStatusNotOrderByCreatedAtDesc(
                "COLD_CHAIN:MC-2026-00001:TEMPERATURE_BREACH", "RESOLVED"))
                .thenReturn(Optional.of(existing));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        Notification result = notificationService.notifyWithDedup(
                "Cold-Chain Excursion Escalated",
                "Temp 15C",
                Notification.NotificationType.COLD_CHAIN_ALERT,
                "CRITICAL",
                "COLD_CHAIN",
                "COLD_CHAIN:MC-2026-00001:TEMPERATURE_BREACH",
                "/app/cold-chain",
                "BATCH",
                "MC-2026-00001",
                null,
                org,
                null
        );

        assertThat(result.getOccurrenceCount()).isEqualTo(2);
        assertThat(result.getSeverity()).isEqualTo("CRITICAL");
        verify(notificationRepository).save(existing);
    }

    @Test
    void updateStatusEnforcesOrganizationOwnership() {
        Organization orgA = Organization.builder().id(UUID.randomUUID()).name("Org A").type(OrgType.MANUFACTURER).build();
        Organization orgB = Organization.builder().id(UUID.randomUUID()).name("Org B").type(OrgType.PHARMACY).build();
        User userB = User.builder().id(UUID.randomUUID()).role(Role.PHARMACY).organization(orgB).build();

        UUID notifId = UUID.randomUUID();
        Notification notif = Notification.builder()
                .id(notifId)
                .title("Alert")
                .message("Msg")
                .notificationType(Notification.NotificationType.RECALL_ALERT)
                .organization(orgA)
                .build();

        when(notificationRepository.findById(notifId)).thenReturn(Optional.of(notif));

        assertThatThrownBy(() -> notificationService.updateStatus(notifId, "ACKNOWLEDGED", userB))
                .isInstanceOf(ForbiddenActionException.class);
    }

    @Test
    void updateStatusBlocksNonAdminFromMutatingGlobalLegacyNotification() {
        Organization orgB = Organization.builder().id(UUID.randomUUID()).name("Org B").type(OrgType.MANUFACTURER).build();
        User userB = User.builder().id(UUID.randomUUID()).role(Role.MANUFACTURER).organization(orgB).build();

        UUID notifId = UUID.randomUUID();
        Notification globalLegacy = Notification.builder()
                .id(notifId)
                .title("Legacy Shortage")
                .message("Msg")
                .notificationType(Notification.NotificationType.PREDICTED_SHORTAGE)
                .build();

        when(notificationRepository.findById(notifId)).thenReturn(Optional.of(globalLegacy));

        assertThatThrownBy(() -> notificationService.updateStatus(notifId, "ACKNOWLEDGED", userB))
                .isInstanceOf(ForbiddenActionException.class);
    }
}
