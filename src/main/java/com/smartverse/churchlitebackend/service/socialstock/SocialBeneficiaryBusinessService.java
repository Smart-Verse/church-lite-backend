package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.common.RequestData;
import com.smartverse.churchlitebackend.common.ResponseData;
import com.smartverse.churchlitebackend.dtos.SocialBeneficiaryDTO;
import com.smartverse.churchlitebackend.entities.SocialBeneficiaryEntity;
import com.smartverse.churchlitebackend.enums.TypePersonChurch;
import com.smartverse.churchlitebackend.repository.socialstock.StockBeneficiaries;
import com.smartverse.churchlitebackend.repository.socialstock.StockMembers;
import com.smartverse.churchlitebackend.repository.socialstock.StockMovements;
import com.smartverse.churchlitebackend.services.SocialBeneficiaryService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.regex.Pattern;

import static com.smartverse.churchlitebackend.service.socialstock.StockRules.invalid;

@Service
public class SocialBeneficiaryBusinessService extends SocialBeneficiaryService {
    private static final Pattern ACTIVE_LOOKUP = Pattern.compile(
            "active\\s+eq\\s+true(?:\\s+and\\s+responsibleName\\s+eq\\s+(.+))?");

    private final StockBeneficiaries beneficiaries;
    private final StockMovements movements;
    private final StockMembers members;

    public SocialBeneficiaryBusinessService(StockBeneficiaries beneficiaries, StockMovements movements,
                                            StockMembers members) {
        this.beneficiaries = beneficiaries;
        this.movements = movements;
        this.members = members;
    }

    @Override
    @Transactional(readOnly = true)
    public ResponseData getAll(RequestData input) {
        var lookup = ACTIVE_LOOKUP.matcher(input.filter == null ? "" : input.filter.strip());
        if (!lookup.matches()) return super.getAll(input);

        var name = lookup.group(1) == null ? "" : lookup.group(1).strip();
        var page = beneficiaries.findByActiveTrueAndResponsibleNameContainingIgnoreCase(name,
                PageRequest.of(Math.max(1, input.offset) - 1, input.size, createSort(input.order).and(Sort.by("id"))));
        var output = new ResponseData();
        output.contents = dtoConverter.toDTO(page.getContent(), input.displayFields);
        output.total = Math.toIntExact(page.getTotalElements());
        output.size = page.getSize();
        output.offset = page.getNumber();
        return output;
    }

    @Override
    @Transactional
    public SocialBeneficiaryDTO save(SocialBeneficiaryDTO input) {
        var beneficiary = new SocialBeneficiaryEntity();
        copy(input, beneficiary);
        return dtoConverter.toDTO(beneficiaries.save(beneficiary), null);
    }

    @Override
    @Transactional
    public SocialBeneficiaryDTO update(SocialBeneficiaryDTO input, UUID id) {
        var beneficiary = beneficiaries.lock(id).orElseThrow(() -> invalid("social_stock_beneficiary_invalid"));
        copy(input, beneficiary);
        return dtoConverter.toDTO(beneficiary, null);
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        var beneficiary = beneficiaries.lock(id).orElseThrow(() -> invalid("social_stock_beneficiary_invalid"));
        if (movements.existsByBeneficiary_Id(id)) throw invalid("social_stock_beneficiary_has_movements");
        beneficiaries.delete(beneficiary);
    }

    private void copy(SocialBeneficiaryDTO input, SocialBeneficiaryEntity target) {
        if (input.responsibleName == null || input.responsibleName.isBlank() || input.responsibleName.length() > 255
                || (input.phone != null && input.phone.length() > 80)
                || (input.neighborhood != null && input.neighborhood.length() > 255)
                || (input.familyMembersCount != null && input.familyMembersCount < 1)) {
            throw invalid("social_stock_beneficiary_data_invalid");
        }
        var linkedPersonId = input.linkedPersonId;
        if (linkedPersonId != null && !linkedPersonId.equals(target.getLinkedPersonId())
                && !members.existsByPerson_IdAndPerson_Type(linkedPersonId, TypePersonChurch.MEMBER)) {
            throw invalid("social_stock_beneficiary_member_invalid");
        }
        target.setLinkedPersonId(linkedPersonId);
        target.setResponsibleName(input.responsibleName.strip());
        target.setPhone(input.phone);
        target.setNeighborhood(input.neighborhood);
        target.setAddress(input.address);
        target.setFamilyMembersCount(input.familyMembersCount);
        target.setNotes(input.notes);
        target.setActive(input.active);
    }
}
