package com.smartverse.churchlitebackend.service.memberportal;

import com.smartverse.churchlitebackend.config.security.model.UserSupplierEntity;
import com.smartverse.churchlitebackend.entities.PersonEntity;

public final class MemberAccountIdentity {
    private MemberAccountIdentity() {}

    public static boolean matches(PersonEntity person, UserSupplierEntity account) {
        var documents = person.getPersonalDocs();
        var contact = person.getPersonalEmail();
        var memberCpf = normalizeCpf(documents == null ? null : documents.getCpf());
        var memberEmail = normalizeEmail(contact == null ? null : contact.getEmail());
        return !memberCpf.isEmpty() && !memberEmail.isEmpty()
                && memberCpf.equals(normalizeCpf(account.getCpf()))
                && memberEmail.equalsIgnoreCase(normalizeEmail(account.getEmail()));
    }

    private static String normalizeCpf(String value) {
        return value == null ? "" : value.replaceAll("\\D", "");
    }

    private static String normalizeEmail(String value) {
        return value == null ? "" : value.strip();
    }
}
