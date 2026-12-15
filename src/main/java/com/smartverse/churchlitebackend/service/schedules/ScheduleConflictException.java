package com.smartverse.churchlitebackend.service.schedules;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.dtos.ScheduleConflictDTO;
import org.springframework.http.HttpStatus;

public class ScheduleConflictException extends ServiceException {
    private final ScheduleConflictDTO conflict;

    public ScheduleConflictException(ScheduleConflictDTO conflict) {
        super(HttpStatus.CONFLICT, "schedule_member_already_assigned");
        this.conflict = conflict;
    }

    public ScheduleConflictDTO getConflict() { return conflict; }
}
