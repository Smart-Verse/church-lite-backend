package com.smartverse.churchlitebackend.service.agenda;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.dtos.ChurchConfigurationDTO;
import com.smartverse.churchlitebackend.repository.agenda.AgendaChurches;
import com.smartverse.churchlitebackend.services.ChurchConfigurationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class ChurchAgendaConfigurationService extends ChurchConfigurationService {
    private final AgendaChurches churches;

    public ChurchAgendaConfigurationService(AgendaChurches churches) {
        this.churches = churches;
    }

    @Override
    @Transactional
    public ChurchConfigurationDTO save(ChurchConfigurationDTO input) {
        input.publicAgendaEnabled = true;
        return super.save(input);
    }

    @Override
    @Transactional
    public ChurchConfigurationDTO update(ChurchConfigurationDTO input, UUID id) {
        var church = churches.lock(id).orElseThrow(
                () -> new ServiceException(HttpStatus.NOT_FOUND, "agenda_church_not_found"));
        input.publicAgendaEnabled = church.isPublicAgendaEnabled();
        return super.update(input, id);
    }
}
