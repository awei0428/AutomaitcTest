package com.graduation.smartwebtest.dom;

public record LocatorCandidate(String strategy, String value, String name, Boolean verifiedUnique) {
    public LocatorCandidate withVerifiedUnique(boolean unique) {
        return new LocatorCandidate(strategy, value, name, unique);
    }
}
