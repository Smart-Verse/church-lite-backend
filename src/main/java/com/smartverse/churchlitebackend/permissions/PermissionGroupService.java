package com.smartverse.churchlitebackend.permissions;

import com.potatotech.authorization.exception.ServiceException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import com.smartverse.churchlitebackend_gen.PermissionDenialDTO;
import com.smartverse.churchlitebackend_gen.PermissionGroupDTO;

@Service
public class PermissionGroupService {

 private final JdbcTemplate jdbc;

 public PermissionGroupService(JdbcTemplate jdbc) {
  this.jdbc = jdbc;
 }

 public List<PermissionGroupDTO> findAll() {
  return jdbc.query(
          """
          SELECT
              id,
              name,
              description,
              active
          FROM user_permission_group
          ORDER BY lower(name)
          """,
          (rs, row) -> group(
                  rs.getObject("id", UUID.class),
                  rs.getString("name"),
                  rs.getString("description"),
                  rs.getBoolean("active")
          )
  );
 }

 public boolean isDenied(
         UUID userId,
         String resource,
         String permission
 ) {
  Integer count = jdbc.queryForObject(
          """
          SELECT count(*)
          FROM user_permission_group_denial d
          JOIN user_permission_group g
              ON g.id = d.group_id
              AND g.active = true
          JOIN user_permission_group_member m
              ON m.group_id = g.id
          WHERE m.user_id = ?
            AND d.resource = ?
            AND d.permission = ?
          """,
          Integer.class,
          userId,
          resource,
          permission
  );

  return count != null && count > 0;
 }

 @Transactional
 public PermissionGroupDTO create(
         PermissionGroupDTO request
 ) {
  validate(request);

  UUID id = UUID.randomUUID();

  jdbc.update(
          """
          INSERT INTO user_permission_group (
              id,
              name,
              description,
              active
          )
          VALUES (?, ?, ?, ?)
          """,
          id,
          request.getName().trim(),
          normalize(request.getDescription()),
          request.isActive()
  );

  replace(id, request);

  return find(id);
 }

 @Transactional
 public PermissionGroupDTO update(
         UUID id,
         PermissionGroupDTO request
 ) {
  validate(request);

  int affectedRows = jdbc.update(
          """
          UPDATE user_permission_group
          SET
              name = ?,
              description = ?,
              active = ?
          WHERE id = ?
          """,
          request.getName().trim(),
          normalize(request.getDescription()),
          request.isActive(),
          id
  );

  if (affectedRows == 0) {
   throw new ServiceException(
           HttpStatus.NOT_FOUND,
           "permission_group_not_found"
   );
  }

  replace(id, request);

  return find(id);
 }

 @Transactional
 public void delete(UUID id) {
  int affectedRows = jdbc.update(
          "DELETE FROM user_permission_group WHERE id = ?",
          id
  );

  if (affectedRows == 0) {
   throw new ServiceException(
           HttpStatus.NOT_FOUND,
           "permission_group_not_found"
   );
  }
 }

 private PermissionGroupDTO find(UUID id) {
  return jdbc.query(
                  """
                  SELECT
                      id,
                      name,
                      description,
                      active
                  FROM user_permission_group
                  WHERE id = ?
                  """,
                  (rs, row) -> group(
                          rs.getObject("id", UUID.class),
                          rs.getString("name"),
                          rs.getString("description"),
                          rs.getBoolean("active")
                  ),
                  id
          )
          .stream()
          .findFirst()
          .orElseThrow(() -> new ServiceException(
                  HttpStatus.NOT_FOUND,
                  "permission_group_not_found"
          ));
 }

 private PermissionGroupDTO group(
         UUID id,
         String name,
         String description,
         boolean active
 ) {
  List<UUID> users = jdbc.query(
          """
          SELECT user_id
          FROM user_permission_group_member
          WHERE group_id = ?
          ORDER BY user_id
          """,
          (rs, row) -> rs.getObject(1, UUID.class),
          id
  );

  List<PermissionDenialDTO> denials = jdbc.query(
          """
          SELECT
              resource,
              permission
          FROM user_permission_group_denial
          WHERE group_id = ?
          ORDER BY resource, permission
          """,
          (rs, row) -> new PermissionDenialDTO(null, 
                  rs.getString(1),
                  rs.getString(2)
          ),
          id
  );

  return new PermissionGroupDTO(
          id,
          name,
          description,
          active,
          users,
          denials
  );
 }

 private void replace(
         UUID id,
         PermissionGroupDTO request
 ) {
  jdbc.update(
          "DELETE FROM user_permission_group_member WHERE group_id = ?",
          id
  );

  jdbc.update(
          "DELETE FROM user_permission_group_denial WHERE group_id = ?",
          id
  );

  if (request.getUserIds() != null) {
   request.getUserIds()
           .stream()
           .distinct()
           .forEach(userId -> jdbc.update(
                   """
                   INSERT INTO user_permission_group_member (
                       group_id,
                       user_id
                   )
                   VALUES (?, ?)
                   """,
                   id,
                   userId
           ));
  }

  if (request.getDenials() != null) {
   request.getDenials()
           .stream()
           .distinct()
           .forEach(denial -> jdbc.update(
                   """
                   INSERT INTO user_permission_group_denial (
                       group_id,
                       resource,
                       permission
                   )
                   VALUES (?, ?, ?)
                   """,
                   id,
                   denial.getResource(),
                   denial.getPermission()
           ));
  }
 }

 private void validate(PermissionGroupDTO request) {
  if (
          request == null ||
                  request.getName() == null ||
                  request.getName().isBlank()
  ) {
   throw new ServiceException(
           HttpStatus.BAD_REQUEST,
           "permission_group_name_required"
   );
  }
 }

 private String normalize(String value) {
  return value == null || value.isBlank()
          ? null
          : value.trim();
 }
}