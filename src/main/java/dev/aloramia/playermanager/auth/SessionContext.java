package dev.aloramia.playermanager.auth;

public record SessionContext(Session session, Account account) {

    public String csrfToken() {
        return session.csrfToken();
    }

    public String tokenHash() {
        return session.tokenHash();
    }
}
