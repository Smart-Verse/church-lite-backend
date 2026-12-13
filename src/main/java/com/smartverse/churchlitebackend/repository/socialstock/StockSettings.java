package com.smartverse.churchlitebackend.repository.socialstock;

import com.smartverse.churchlitebackend.entities.SocialStockSettingsEntity;
import com.smartverse.churchlitebackend.repositories.SocialStockSettingsRepository;
import jakarta.persistence.LockModeType;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

@Primary
public interface StockSettings extends SocialStockSettingsRepository {
    UUID SETTINGS_ID = UUID.fromString("8de21021-c87a-442c-b9dd-e1ffc1ca12ac");

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SocialStockSettingsEntity s where s.id = :id")
    SocialStockSettingsEntity lock(UUID id);
}
