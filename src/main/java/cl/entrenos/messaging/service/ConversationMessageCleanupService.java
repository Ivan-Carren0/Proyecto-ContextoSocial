package cl.entrenos.messaging.service;

import cl.entrenos.messaging.domain.ConversationMessage;
import cl.entrenos.messaging.persistence.ConversationMessageRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConversationMessageCleanupService {

    private static final int MAX_BATCH_SIZE = 2_000;

    private final ConversationMessageRepository messageRepository;
    private final Clock clock;
    private final int batchSize;

    public ConversationMessageCleanupService(
            ConversationMessageRepository messageRepository,
            Clock clock,
            @Value("${entrenos.messaging.cleanup.batch-size:500}") int batchSize) {
        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("El lote de limpieza de mensajes debe estar entre 1 y 2000.");
        }
        this.messageRepository = messageRepository;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Transactional
    public int deleteExpiredBatch() {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        var expired = messageRepository.findExpiredForCleanup(now, PageRequest.of(0, batchSize));
        if (expired.isEmpty()) {
            return 0;
        }
        int count = expired.size();
        messageRepository.deleteAllInBatch(expired);
        return count;
    }
}
