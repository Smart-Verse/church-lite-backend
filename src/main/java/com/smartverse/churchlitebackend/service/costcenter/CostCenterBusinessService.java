package com.smartverse.churchlitebackend.service.costcenter;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.dtos.CostCenterDTO;
import com.smartverse.churchlitebackend.entities.CostCenterEntity;
import com.smartverse.churchlitebackend.services.CostCenterService;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class CostCenterBusinessService extends CostCenterService {

    private final EntityManager entityManager;

    public CostCenterBusinessService(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public CostCenterDTO get(UUID id) {
        return toDetail(repository.getReferenceById(id));
    }

    @Override
    @Transactional
    public CostCenterDTO update(CostCenterDTO obj, UUID id) {
        var current = repository.findById(id).orElseThrow(
                () -> new ServiceException(HttpStatus.NOT_FOUND, "cost_center_not_found"));
        if (obj.getParentCode() != null) {
            var parent = repository.findById(obj.getParentCode().getId()).orElseThrow(
                    () -> new ServiceException(HttpStatus.UNPROCESSABLE_ENTITY, "cost_center_parent_not_found"));
            current.setParentCode(parent);
        }
        current.setDescription(obj.getDescription());
        current.setCodeTree(obj.getCodeTree());
        return toDetail(current);
    }

    private CostCenterDTO toDetail(CostCenterEntity entity) {
        var dto = dtoConverter.toDTO(entity, null);
        var parent = entity.getParentCode();
        if (parent != null) {
            var parentDto = new CostCenterDTO();
            parentDto.setId(parent.getId());
            parentDto.setDescription(parent.getDescription());
            parentDto.setCodeTree(parent.getCodeTree());
            dto.setParentCode(parentDto);
        }
        return dto;
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        var entity = repository.findById(id).orElse(null);
        if (entity != null) {
            if (entity.getParentCode() != null) {
                var parent = repository.findById(entity.getParentCode().getId()).orElse(null);
                parent.getChildren().remove(entity);
                entityManager.merge(parent);
            } else {
                entityManager.remove(entity);
            }
        }
    }
}
