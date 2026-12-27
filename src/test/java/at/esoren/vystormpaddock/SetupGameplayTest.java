package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;

import Vystorm.vystorm_core._uiMethods.settings.SetupDefinition;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * T-364 (1.23.0): the setup.yml gameplay section parses with Core's own parser against the shipped config.yml, lists
 * every gameplay switch of the audit, and a fresh install starts with all of them off; races and menus stay on.
 */
class SetupGameplayTest {
    private static final List<String> GAMEPLAY = List.of("claims.enabled", "auto-claim-on-tame", "claim-foals",
            "pets-protection.enabled", "protect-from-environment", "stable.enabled", "stable-rest.enabled", "mount-on-summon",
            "call.enabled", "call-across-worlds", "training.enabled");

    private static SetupDefinition.Target t(String path) { return new SetupDefinition.Target("config.yml", path); }

    @Test void givenShippedSetup_whenParsedByCore_thenEveryGameplaySwitchIsDeclaredAndStartsOff() throws Exception {
        var setup = SetupDefinition.fromResources(Path.of("src/main/resources"));
        var gameplay = setup.gameplay();
        assertTrue(gameplay.declared());
        for (String path : GAMEPLAY) assertTrue(gameplay.switches().contains(t(path)), path);
        assertEquals(GAMEPLAY.size(), gameplay.switches().size(), "no switch outside the audit row");
        var inert = gameplay.inertValues();
        for (String path : GAMEPLAY) assertEquals(false, inert.get(t(path)), path);
        for (String stays : List.of("races.enabled", "betting.enabled", "trade.enabled", "stable-menu.enabled", "herd-book.enabled"))
            assertFalse(gameplay.switches().contains(t(stays)), stays + " is not gameplay (owner-approved audit)");
    }

    @Test void givenEveryGroup_whenRead_thenItHasAllSevenLanguagesAndTheChoicesResolve() throws Exception {
        var gameplay = SetupDefinition.fromResources(Path.of("src/main/resources")).gameplay();
        for (var group : gameplay.groups()) {
            for (String code : List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el")) {
                assertFalse(group.label().getOrDefault(code, "").isBlank(), group.id() + " label " + code);
                assertFalse(group.description().getOrDefault(code, "").isBlank(), group.id() + " description " + code);
            }
        }
        assertEquals(Set.of("claims", "stable", "training"), gameplay.groupsOf("all"));
        assertEquals(Set.of("claims"), gameplay.groupsOf("claims-only"));
        assertEquals(Set.of(), gameplay.groupsOf("none"));
        // "all" restores the jar defaults (true and the jar-false opt-ins stay false)
        var all = gameplay.values(gameplay.groupsOf("all"), target -> target.path().equals("protect-from-environment")
                || target.path().equals("call-across-worlds") ? Boolean.FALSE : Boolean.TRUE);
        assertEquals(true, all.get(t("claims.enabled")));
        assertEquals(false, all.get(t("call-across-worlds")));
    }
}
