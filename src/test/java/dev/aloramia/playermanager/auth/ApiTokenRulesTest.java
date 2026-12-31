package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.web.ApiException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiTokenRulesTest {

    @Test
    void validatesNames() {
        assertEquals("My Token", ApiTokenRules.validateName("  My Token  "));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateName(""));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateName("x".repeat(65)));
    }

    @Test
    void scopesMustBeSubsetOfCreator() {
        List<String> creator = List.of("playermanager.moderation.view", "playermanager.moderation.kick");
        List<String> scopes = ApiTokenRules.validateScopes(
                List.of("playermanager.moderation.view"), creator);
        assertEquals(List.of("playermanager.moderation.view"), scopes);

        assertThrows(ApiException.class, () -> ApiTokenRules.validateScopes(
                List.of("playermanager.moderation.ban"), creator));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateScopes(List.of("*"), creator));
    }

    @Test
    void ownerCanIssueWildcard() {
        List<String> scopes = ApiTokenRules.validateScopes(List.of("*"), List.of("*"));
        assertEquals(List.of("*"), scopes);
    }

    @Test
    void rejectsMalformedScopesAndEmptyLists() {
        List<String> creator = List.of("*");
        assertThrows(ApiException.class, () -> ApiTokenRules.validateScopes(null, creator));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateScopes(List.of(), creator));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateScopes(List.of("  "), creator));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateScopes(List.of("bukkit.command"), creator));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateScopes(List.of("playermanager.a,b"), creator));
    }

    @Test
    void expiryDaysAreOptionalAndBounded() {
        assertEquals(null, ApiTokenRules.validateExpiryDays(null));
        assertEquals(null, ApiTokenRules.validateExpiryDays(0));
        assertEquals(30, ApiTokenRules.validateExpiryDays(30));
        assertThrows(ApiException.class, () -> ApiTokenRules.validateExpiryDays(366));
    }
}