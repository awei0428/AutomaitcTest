package com.graduation.smartwebtest.dom;

import java.util.List;

public record DomElement(
    String elementId,
    String tagName,
    String type,
    String role,
    String id,
    String name,
    String placeholder,
    String ariaLabel,
    String label,
    String text,
    String href,
    List<DomOption> options,
    List<LocatorCandidate> locatorCandidates,
    Integer maxLength,
    Integer minLength,
    Boolean required,
    String pattern,
    String pagePath
) {
    public DomElement(String elementId, String tagName, String type, String role, String id, String name,
                      String placeholder, String ariaLabel, String label, String text, String href,
                      List<DomOption> options, List<LocatorCandidate> locatorCandidates) {
        this(elementId, tagName, type, role, id, name, placeholder, ariaLabel, label, text, href,
            options, locatorCandidates, null, null, null, null, null);
    }

    public DomElement withCandidates(List<LocatorCandidate> candidates) {
        return new DomElement(elementId, tagName, type, role, id, name, placeholder,
            ariaLabel, label, text, href, options, candidates,
            maxLength, minLength, required, pattern, pagePath);
    }

    public DomElement onPage(String scopedId, String path) {
        return new DomElement(scopedId, tagName, type, role, id, name, placeholder,
            ariaLabel, label, text, href, options, locatorCandidates,
            maxLength, minLength, required, pattern, path);
    }
}
