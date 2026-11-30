package net.fabricmc.loader.vellum;

import net.fabricmc.loader.api.metadata.ContactInformation;
import net.fabricmc.loader.api.metadata.Person;

public final class PersonImpl implements Person {
    private final String name;
    private final ContactInformation contact;

    public PersonImpl(String name, ContactInformation contact) {
        this.name = name;
        this.contact = contact;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public ContactInformation getContact() {
        return contact;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PersonImpl p && p.name.equals(name) && p.contact.equals(contact);
    }

    @Override
    public int hashCode() {
        return name.hashCode() * 31 + contact.hashCode();
    }

    @Override
    public String toString() {
        return name;
    }
}
