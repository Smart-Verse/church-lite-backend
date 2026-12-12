package com.smartverse.churchlitebackend.permissions;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import com.smartverse.churchlitebackend_gen.PermissionGroupDTO;
import com.smartverse.churchlitebackend_gen.PermissionResourceDTO;

@RestController
@RequestMapping("/permission-groups")
public class PermissionGroupController {

 private final PermissionGroupService service;
 private final PermissionCatalogService catalog;

 public PermissionGroupController(
         PermissionGroupService service,
         PermissionCatalogService catalog
 ) {
  this.service = service;
  this.catalog = catalog;
 }

 @GetMapping
 public List<PermissionGroupDTO> findAll() {
  return service.findAll();
 }

 @GetMapping("/resources")
 public List<PermissionResourceDTO> resources() {
  return catalog.resources();
 }

 @PostMapping
 public PermissionGroupDTO create(
         @RequestBody PermissionGroupDTO request
 ) {
  return service.create(request);
 }

 @PutMapping("/{id}")
 public PermissionGroupDTO update(
         @PathVariable UUID id,
         @RequestBody PermissionGroupDTO request
 ) {
  return service.update(id, request);
 }

 @DeleteMapping("/{id}")
 public ResponseEntity<Void> delete(@PathVariable UUID id) {
  service.delete(id);

  return ResponseEntity.noContent().build();
 }
}