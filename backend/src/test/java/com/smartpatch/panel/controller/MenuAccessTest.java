package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.*;
import com.smartpatch.panel.model.entity.User;
import com.smartpatch.panel.security.MenuAccess;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class MenuAccessTest {
    private final User user = new User();

    @Test
    void campusDraftsRequireCadEditor() {
        user.setRole("VIEWER");
        user.setMenuPaths("/cad-imports");
        assertThat(MenuAccess.allows(user, "GET", "/cad/campuses/8")).isTrue();
        assertThat(MenuAccess.allows(user, "GET", "/cad/campuses/8/draft")).isFalse();
        assertThat(MenuAccess.allows(user, "GET", "/cad/campuses/drafts")).isFalse();
        assertThat(MenuAccess.allows(user, "POST", "/cad/campuses/8/publish")).isFalse();
        user.setRole("ADMIN");
        assertThat(MenuAccess.allows(user, "PUT", "/cad/campuses/8/draft")).isTrue();
        user.setMenuPaths("/building-workbench");
        assertThat(MenuAccess.allows(user, "GET", "/cad/campuses")).isFalse();
    }

    @Test
    void onlyFixedAdminManagesUsers() {
        user.setRole("SUPER_ADMIN");
        user.setUsername("other");
        assertThat(MenuAccess.allows(user, "DELETE", "/users/2")).isFalse();
        user.setUsername("admin");
        assertThat(MenuAccess.allows(user, "DELETE", "/users/2")).isTrue();
    }

    @Test
    void viewerCannotMutateEvenAssignedResources() {
        user.setRole("VIEWER");
        user.setMenuPaths("/ports,/service/commands");
        assertThat(MenuAccess.allows(user, "GET", "/port-overview")).isTrue();
        for (String method : new String[]{"POST", "PATCH", "PUT", "DELETE"}) {
            assertThat(MenuAccess.allows(user, method, "/port-overview/ports/1/led")).isFalse();
            assertThat(MenuAccess.allows(user, method, "/alerts/1/ack")).isFalse();
        }
    }

    @Test
    void adminIsLimitedToAssignedMenus() {
        user.setRole("ADMIN");
        user.setMenuPaths("/info-points");
        assertThat(MenuAccess.allows(user, "POST", "/info-points")).isTrue();
        assertThat(MenuAccess.allows(user, "GET", "/floors/options")).isTrue();
        assertThat(MenuAccess.allows(user, "PUT", "/floors/1")).isFalse();
        assertThat(MenuAccess.allows(user, "GET", "/devices")).isFalse();
        assertThat(MenuAccess.allows(user, "GET", "/users")).isFalse();
        assertThat(MenuAccess.allows(user, "POST", "/unknown")).isFalse();
    }

    @Test
    void invalidGrantsRejected() {
        for (String grant : new String[]{null, "", "/users", "/ports,/unknown"}) {
            assertThatThrownBy(() -> MenuAccess.validate(grant)).isInstanceOf(ResponseStatusException.class);
        }
    }
}
