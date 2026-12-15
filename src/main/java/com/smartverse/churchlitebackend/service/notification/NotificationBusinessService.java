package com.smartverse.churchlitebackend.service.notification;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.repository.notification.NotificationCustomRepository;
import com.smartverse.churchlitebackend.converters.NotificationDTOConverter;
import com.smartverse.churchlitebackend.dtos.NotificationDTO;
import com.smartverse.churchlitebackend.entities.NotificationEntity;
import com.smartverse.churchlitebackend.entities.UserConfigurationEntity;
import com.smartverse.churchlitebackend.enums.AppointmentStatus;
import com.smartverse.churchlitebackend.enums.NotificationType;
import com.smartverse.churchlitebackend.repositories.AppointmentsRepository;
import com.smartverse.churchlitebackend.repositories.UserConfigurationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationBusinessService {
    private static final Logger log = LoggerFactory.getLogger(NotificationBusinessService.class);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");
    private static final String PUBLIC_FIELDS = "id,type,title,message,createdAt,readAt,referenceType,referenceId,actionUrl";

    private final NotificationCustomRepository repository;
    private final UserConfigurationRepository userRepository;
    private final AppointmentsRepository appointmentsRepository;
    private final NotificationDTOConverter converter;

    public NotificationBusinessService(NotificationCustomRepository repository,
                                       UserConfigurationRepository userRepository,
                                       AppointmentsRepository appointmentsRepository,
                                       NotificationDTOConverter converter) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.appointmentsRepository = appointmentsRepository;
        this.converter = converter;
    }

    @Transactional
    public List<NotificationDTO> listCurrentUser(boolean unreadOnly) {
        var accessId = RequestUserContext.getRequired();
        if (RequestUserContext.isStaff()) {
            userRepository.findAll().stream().filter(user -> accessId.equals(user.getHash())).findFirst()
                    .ifPresent(this::materializeAppointmentReminders);
        }
        return converter.toDTO(repository.findVisible(accessId, RequestUserContext.isStaff(), unreadOnly), PUBLIC_FIELDS);
    }

    @Transactional(readOnly = true)
    public int unreadCount() {
        return repository.findVisible(RequestUserContext.getRequired(), RequestUserContext.isStaff(), true).size();
    }

    @Transactional
    public NotificationDTO markRead(UUID notificationId) {
        var accessId = RequestUserContext.getRequired();
        var notification = repository.findById(notificationId)
                .filter(item -> accessId.equals(item.getRecipientAccessId()) ||
                        (RequestUserContext.isStaff() && item.getRecipient() != null && accessId.equals(item.getRecipient().getHash())))
                .orElseThrow(() -> new ServiceException(HttpStatus.NOT_FOUND, "notification_not_found"));
        if (notification.getReadAt() == null) {
            notification.setReadAt(LocalDateTime.now());
            repository.save(notification);
        }
        return converter.toDTO(notification, PUBLIC_FIELDS);
    }

    @Transactional
    public void markAllRead() {
        var now = LocalDateTime.now();
        var notifications = repository.findVisible(RequestUserContext.getRequired(), RequestUserContext.isStaff(), true);
        notifications.forEach(item -> item.setReadAt(now));
        repository.saveAll(notifications);
    }

    @Transactional
    public void create(UserConfigurationEntity recipient, NotificationType type, String title, String message,
                       String referenceType, UUID referenceId, String actionUrl, String deduplicationKey) {
        if (recipient == null) {
            log.warn("notification_skipped type={} referenceType={} referenceId={} reason=recipient_missing", type, referenceType, referenceId);
            return;
        }
        if (repository.existsByDeduplicationKey(deduplicationKey)) {
            log.info("notification_skipped recipientId={} type={} referenceType={} referenceId={} reason=duplicate", recipient.getId(), type, referenceType, referenceId);
            return;
        }
        var notification = new NotificationEntity();
        notification.setRecipient(recipient);
        notification.setType(type);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setCreatedAt(LocalDateTime.now());
        notification.setReferenceType(referenceType);
        notification.setReferenceId(referenceId);
        notification.setActionUrl(actionUrl);
        notification.setDeduplicationKey(deduplicationKey);
        repository.save(notification);
        log.info("notification_created notificationId={} recipientId={} type={} referenceType={} referenceId={} deduplicationKey={}",
                notification.getId(), recipient.getId(), type, referenceType, referenceId, deduplicationKey);
    }

    @Transactional
    public void createForAccess(UUID accessId, NotificationType type, String title, String message,
                                String referenceType, UUID referenceId, String actionUrl, String deduplicationKey) {
        if (accessId == null || repository.existsByDeduplicationKey(deduplicationKey)) return;
        var notification = new NotificationEntity();
        notification.setRecipientAccessId(accessId);
        notification.setType(type);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setCreatedAt(LocalDateTime.now());
        notification.setReferenceType(referenceType);
        notification.setReferenceId(referenceId);
        notification.setActionUrl(actionUrl);
        notification.setDeduplicationKey(deduplicationKey);
        repository.save(notification);
    }

    private void materializeAppointmentReminders(UserConfigurationEntity recipient) {
        var now = LocalDateTime.now();
        appointmentsRepository.findAll().stream()
                .filter(item -> item.getUserConfiguration() != null
                        && recipient.getId().equals(item.getUserConfiguration().getId())
                        && item.getInitialDate() != null
                        && item.getInitialDate().isAfter(now)
                        && item.getStatus() != AppointmentStatus.CANCELLED
                        && item.getApprovalStatus() == com.smartverse.churchlitebackend.enums.AppointmentApprovalStatus.APPROVED)
                .forEach(item -> {
                    var remaining = Duration.between(now, item.getInitialDate());
                    var eventName = item.getEventsType() == null ? item.getDescription() : item.getEventsType().getName();
                    if (remaining.compareTo(Duration.ofHours(1)) <= 0) {
                        create(recipient, NotificationType.APPOINTMENT_1_HOUR, "Compromisso em até 1 hora",
                                eventName + " — " + item.getInitialDate().format(DATE_TIME), "APPOINTMENT", item.getId(),
                                "/home/scheduler", "appointment:" + item.getId() + ":1h");
                    } else if (remaining.compareTo(Duration.ofHours(24)) <= 0) {
                        create(recipient, NotificationType.APPOINTMENT_24_HOURS, "Compromisso nas próximas 24 horas",
                                eventName + " — " + item.getInitialDate().format(DATE_TIME), "APPOINTMENT", item.getId(),
                                "/home/scheduler", "appointment:" + item.getId() + ":24h");
                    }
                });
    }
}
