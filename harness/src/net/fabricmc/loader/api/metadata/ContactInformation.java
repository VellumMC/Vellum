package net.fabricmc.loader.api.metadata;

import java.util.Map;
import java.util.Optional;
import net.fabricmc.loader.vellum.ContactInformationImpl;

public interface ContactInformation {
    ContactInformation EMPTY = new ContactInformationImpl(Map.of());

    Optional<String> get(String key);

    Map<String, String> asMap();
}
