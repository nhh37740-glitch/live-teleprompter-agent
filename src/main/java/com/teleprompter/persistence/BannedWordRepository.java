package com.teleprompter.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Repository;

@Repository
public class BannedWordRepository {

    private final BannedWordMapper bannedWordMapper;

    public BannedWordRepository(BannedWordMapper bannedWordMapper) {
        this.bannedWordMapper =
                Objects.requireNonNull(bannedWordMapper, "bannedWordMapper must not be null");
    }

    public Map<String, String> loadAll() {
        List<BannedWordEntity> rows =
                bannedWordMapper.selectList(
                        Wrappers.<BannedWordEntity>lambdaQuery()
                                .eq(BannedWordEntity::getEnabled, Boolean.TRUE));
        Map<String, String> mapping = new LinkedHashMap<>();
        for (BannedWordEntity row : rows) {
            if (row == null
                    || row.getWord() == null
                    || row.getWord().isBlank()
                    || row.getReplacement() == null
                    || row.getReplacement().isBlank()) {
                continue;
            }
            mapping.putIfAbsent(row.getWord(), row.getReplacement());
        }
        return Collections.unmodifiableMap(mapping);
    }
}
