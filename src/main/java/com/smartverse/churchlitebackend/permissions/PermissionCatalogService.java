package com.smartverse.churchlitebackend.permissions;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import com.smartverse.churchlitebackend_gen.PermissionResourceDTO;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class PermissionCatalogService {

 private final List<PermissionResourceDTO> resources;

 public PermissionCatalogService(ObjectMapper mapper) throws IOException {
  List<Map<String, Object>> raw = mapper.readValue(
          new ClassPathResource("resources.json").getInputStream(),
          new TypeReference<>() {
          }
  );

  Map<String, List<String>> result = new LinkedHashMap<>();

  for (var item : raw) {
   if (item.get("premissions") instanceof List<?> values) {
    String name = String.valueOf(item.get("resource"));
    if (values.isEmpty() || name.equals("permissionDenial") || name.equals("permissionResource")) {
     continue;
    }

    result.computeIfAbsent(name, key -> new ArrayList<>())
            .addAll(
                    values.stream()
                            .map(String::valueOf)
                            .map(String::toUpperCase)
                            .toList()
            );
   }
  }

  result.put(
          "permissionGroup",
          List.of("CREATE", "VIEW", "UPDATE", "DELETE")
  );

  resources = result.entrySet()
          .stream()
          .map(entry -> new PermissionResourceDTO(null, 
                  entry.getKey(),
                  entry.getValue()
                          .stream()
                          .distinct()
                          .toList()
          ))
          .toList();
 }

 public List<PermissionResourceDTO> resources() {
  return resources;
 }

 public String resolvePermission(String resource, String method) {
  var item = resources.stream()
          .filter(resourcePermission ->
                  resourcePermission.getResource().equals(resource)
          )
          .findFirst();

  if (item.isEmpty()) {
   return null;
  }

  String action = switch (method) {
   case "POST" -> "CREATE";
   case "PUT", "PATCH" -> "UPDATE";
   case "DELETE" -> "DELETE";
   case "GET" -> "VIEW";
   default -> null;
  };

  if (
          action != null &&
                  item.get().getPermissions().contains(action)
  ) {
   return action;
  }

  return item.get().getPermissions().size() == 1
          ? item.get().getPermissions().getFirst()
          : action;
 }

 public String resolveResource(String uri, String contextPath) {
  int prefix = contextPath == null
          ? 0
          : contextPath.length();

  String first = uri
          .substring(Math.min(uri.length(), prefix))
          .replaceFirst("^/+", "")
          .split("/", 2)[0];

  if (first.equals("permission-groups")) {
   return "permissionGroup";
  }

  return resources.stream()
          .map(PermissionResourceDTO::getResource)
          .filter(first::equals)
          .findFirst()
          .orElse(null);
 }
}