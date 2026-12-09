package com.teleprompter.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
public class PromptHistoryRepository {

    private static final Logger log = LoggerFactory.getLogger(PromptHistoryRepository.class);

    private final PromptHistoryMapper promptHistoryMapper;
    private final ObjectMapper objectMapper;

    public PromptHistoryRepository(
            PromptHistoryMapper promptHistoryMapper, ObjectMapper objectMapper) {
        this.promptHistoryMapper =
                Objects.requireNonNull(promptHistoryMapper, "promptHistoryMapper must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public void save(PromptHistoryRecord record) {
        Objects.requireNonNull(record, "record must not be null");
        PromptHistoryEntity entity = new PromptHistoryEntity();
        entity.setRoomId(record.roomId());
        entity.setEventId(record.eventId());
        entity.setSeq(record.seq());
        entity.setPriority(record.priority().name());
        entity.setFinalScript(record.finalScript());
        entity.setActionAdvice(record.actionAdvice());
        entity.setTriggerReason(record.triggerReason());
        entity.setComplianceStatus(record.complianceStatus());
        entity.setHitBannedWords(serializeBannedWords(record));
        try {
            promptHistoryMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            log.debug(
                    "Duplicate prompt_history ignored for roomId={}, eventId={}",
                    record.roomId(),
                    record.eventId());
        }
    }

    private String serializeBannedWords(PromptHistoryRecord record) {
        if (record.hitBannedWords().isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(record.hitBannedWords());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize hitBannedWords", ex);
        }
    }
}
