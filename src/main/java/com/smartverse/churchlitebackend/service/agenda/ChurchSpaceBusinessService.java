package com.smartverse.churchlitebackend.service.agenda;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.dtos.ChurchSpaceDTO;
import com.smartverse.churchlitebackend.services.ChurchSpaceService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChurchSpaceBusinessService extends ChurchSpaceService {
    @Override
    @Transactional
    public ChurchSpaceDTO save(ChurchSpaceDTO input) {
        validate(input);
        return super.save(input);
    }

    @Override
    @Transactional
    public ChurchSpaceDTO update(ChurchSpaceDTO input, java.util.UUID id) {
        validate(input);
        return super.update(input, id);
    }

    @Override
    @Transactional
    public void delete(java.util.UUID id) {
        var space = repository.findById(id).orElseThrow(
                () -> new ServiceException(HttpStatus.NOT_FOUND, "agenda_space_not_found"));
        space.setActive(false);
    }

    private void validate(ChurchSpaceDTO space) {
        if (space.name == null || space.name.isBlank() || space.name.strip().length() > 160
                || space.color == null || !space.color.matches("#[0-9a-fA-F]{6}")
                || space.capacity < 0) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "agenda_space_invalid");
        }
        space.name = space.name.strip();
        if (repository.findAll().stream().anyMatch(other ->
                !other.getId().equals(space.id) && other.getName().equalsIgnoreCase(space.name))) {
            throw new ServiceException(HttpStatus.CONFLICT, "agenda_space_name_exists");
        }
    }
}
