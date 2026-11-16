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
    List<LocatorCandidate> locatorCandidates
) {
    public DomElement withCandidates(List<LocatorCandidate> candidates) {
        return new DomElement(elementId, tagName, type, role, id, name, placeholder,
            ariaLabel, label, text, href, options, candidates);
    }
}
