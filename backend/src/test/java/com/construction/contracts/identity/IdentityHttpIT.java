package com.construction.contracts.identity;

import static org.junit.jupiter.api.Assertions.*;

import com.construction.contracts.ContractsApplication;
import com.construction.contracts.identity.application.IdentityService;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.testcontainers.containers.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class IdentityHttpIT {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void migratedDatabaseSupportsSecureMemberLifecycle() throws Exception {
        String password = UUID.randomUUID().toString();
        try (var mysql = new MySQLContainer<>("mysql:8.4")) {
            mysql.start();
            preparePreviousSchema(mysql);
            try (var context = new SpringApplicationBuilder(ContractsApplication.class).properties(
                "server.port=0",
                "spring.datasource.url=" + mysql.getJdbcUrl(),
                "spring.datasource.username=" + mysql.getUsername(),
                "spring.datasource.password=" + mysql.getPassword(),
                "app.bootstrap.enabled=true",
                "app.bootstrap.code=SITE",
                "app.bootstrap.name=Site Operations",
                "app.bootstrap.email=admin@example.test",
                "app.bootstrap.password=" + password).run("--server.servlet.session.cookie.secure=false")) {
                int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
                assertLegacyOrganizationPreserved(mysql);
                var admin = new Browser(port);
                assertEquals(401, admin.get("/auth/me").statusCode());
                assertEquals(403, admin.send("POST", "/auth/login", login("admin@example.test", password),
                    null, false).statusCode());
                admin.signIn("admin@example.test", password);
                String orgId = body(admin.get("/auth/me")).get("activeOrganizationId").asString();
                String directory = "/organizations/" + orgId + "/members";
                assertEquals(404, admin.get("/organizations/999/members").statusCode());

                var provisioned = admin.send("POST", directory, """
                    {"email":"member@example.test","displayName":"Site Member","roles":["MEMBER"]}
                    """, null, true);
                assertEquals(201, provisioned.statusCode(), provisioned.body());
                var created = body(provisioned);
                var member = new Browser(port);
                String activation = json.writeValueAsString(java.util.Map.of(
                    "token", created.get("activationToken").asString(), "password", password));
                assertEquals(204, member.send("POST", "/auth/activation", activation, null, true).statusCode());
                assertEquals(400, member.send("POST", "/auth/activation", activation, null, true).statusCode());
                member.signIn("member@example.test", password);
                assertEquals(403, member.get(directory).statusCode());

                String memberId = created.get("member").get("userId").asString();
                String projectPath = verifyProjects(admin, member, memberId);
                context.getBean(IdentityService.class).bootstrap("OTHER", "Other organization",
                    "other@example.test", password);
                var other = new Browser(port);
                other.signIn("other@example.test", password);
                assertEquals(404, other.get(projectPath).statusCode());
                assertEquals(201, other.send("POST", "/projects", projectInput("SITE-A"), null, true).statusCode());
                String path = directory + "/" + memberId;
                verifyPartners(admin, member, other, projectPath, path);
                verifyDrafts(admin, member, other, projectPath, memberId);

                String disable = "{\"enabled\":false,\"roles\":[\"MEMBER\"]}";
                assertEquals(428, admin.send("PATCH", path, disable, null, true).statusCode());
                assertEquals(200, admin.send("PATCH", path, disable, "\"1\"", true).statusCode());
                assertEquals(412, admin.send("PATCH", path, disable, "\"1\"", true).statusCode());
                assertEquals(404, member.get(directory).statusCode());
                assertEquals(404, member.get(projectPath).statusCode());
                assertEquals(204, admin.send("POST", "/auth/logout", null, null, true).statusCode());
                assertEquals(401, admin.get("/auth/me").statusCode());
            }
        }
    }

    private void preparePreviousSchema(MySQLContainer<?> mysql) throws Exception {
        var flyway = Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
            .target("2").load();
        assertEquals(2, flyway.migrate().migrationsExecuted);
        try (var connection = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO organizations (code, name, status) VALUES ('LEGACY', 'Existing organization', 'ACTIVE')
                """);
        }
        var partnerSchema = Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
            .target("3").load();
        assertEquals(1, partnerSchema.migrate().migrationsExecuted);
        try (var connection = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO business_partners (organization_id, reference_code, legal_name, status)
                SELECT id, 'LEGACY-PARTNER', 'Existing partner', 'ACTIVE' FROM organizations WHERE code = 'LEGACY'
                """);
        }
    }

    private void assertLegacyOrganizationPreserved(MySQLContainer<?> mysql) throws Exception {
        try (var connection = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             var statement = connection.createStatement();
             var row = statement.executeQuery("""
                 SELECT o.name, p.legal_name FROM organizations o JOIN business_partners p ON p.organization_id = o.id
                 WHERE o.code = 'LEGACY' AND p.reference_code = 'LEGACY-PARTNER'
                 """)) {
            assertTrue(row.next());
            assertEquals("Existing organization", row.getString("name"));
            assertEquals("Existing partner", row.getString("legal_name"));
        }
    }

    private String verifyProjects(Browser admin, Browser member, String memberId) throws Exception {
        assertEquals(0, body(member.get("/projects")).get("total").asInt());
        assertEquals(403, member.send("POST", "/projects", projectInput("SITE-A"), null, true).statusCode());
        var created = admin.send("POST", "/projects", projectInput("site-a"), null, true);
        assertEquals(201, created.statusCode(), created.body());
        assertEquals("SITE-A", body(created).get("code").asString());
        String path = created.headers().firstValue("Location").orElseThrow().substring("/api/v1".length());
        assertEquals(409, admin.send("POST", "/projects", projectInput("SITE-A"), null, true).statusCode());
        assertEquals(404, member.get(path).statusCode());

        String roles = json.writeValueAsString(java.util.Map.of("assignments",
            java.util.List.of(java.util.Map.of("userId", memberId, "roles", java.util.List.of("PROJECT_VIEWER")))));
        assertEquals(200, admin.send("PUT", path + "/members", roles, "\"0\"", true).statusCode());
        assertEquals(200, member.get(path).statusCode());
        assertEquals(1, body(member.get("/projects")).get("total").asInt());
        assertEquals(403, member.get(path + "/members").statusCode());
        assertEquals(403, member.get(path + "/partner-options").statusCode());
        assertEquals(412, admin.send("PATCH", path, "{}", "\"0\"", true).statusCode());
        assertEquals(200, admin.send("PUT", path + "/members", "{\"assignments\":[]}", "\"1\"", true).statusCode());
        assertEquals(404, member.get(path).statusCode());
        assertEquals(200, admin.send("PUT", path + "/members", roles.replace("PROJECT_VIEWER", "CONTRACT_EDITOR"),
            "\"2\"", true).statusCode());
        return path;
    }

    private void verifyPartners(Browser admin, Browser member, Browser other, String projectPath,
                                String membershipPath) throws Exception {
        String input = """
            {"referenceCode":"steel_1","legalName":"Steel & Co","registrationIdentifier":"REG-1",
             "contactEmail":"office@example.test"}
            """;
        var created = admin.send("POST", "/partners", input, null, true);
        assertEquals(201, created.statusCode(), created.body());
        assertEquals("STEEL_1", body(created).get("referenceCode").asString());
        String path = created.headers().firstValue("Location").orElseThrow().substring("/api/v1".length());
        String version = created.headers().firstValue("ETag").orElseThrow();
        assertEquals(409, admin.send("POST", "/partners", input.replace("steel_1", "STEEL_1"), null, true).statusCode());
        assertEquals(201, admin.send("POST", "/partners", """
            {"referenceCode":"STEELX1","legalName":"Steel Supply"}
            """, null, true).statusCode());
        assertEquals(1, body(admin.get("/partners?q=steel_")).get("total").asInt());
        assertEquals(2, body(admin.get("/partners?q=Steel&size=1")).get("total").asInt());
        assertEquals(1, body(admin.get("/partners?q=Steel&size=1&page=1")).get("items").size());
        assertEquals(0, body(other.get("/partners")).get("total").asInt());
        assertEquals(404, other.get(path).statusCode());
        assertEquals(201, other.send("POST", "/partners", input, null, true).statusCode());
        assertEquals(403, member.get("/partners").statusCode());
        assertEquals(403, member.send("POST", "/partners", input, null, true).statusCode());

        String lookup = projectPath + "/partner-options?q=steel_";
        assertEquals(404, other.get(lookup).statusCode());
        var options = member.get(lookup);
        assertEquals(200, options.statusCode(), options.body());
        assertEquals(1, body(options).get("total").asInt());
        var option = body(options).get("items").get(0);
        assertEquals(body(created).get("id"), option.get("id"));
        assertEquals("STEEL_1", option.get("referenceCode").asString());
        assertEquals("Steel & Co", option.get("legalName").asString());
        assertEquals(3, option.size());

        assertEquals(200, admin.send("PATCH", membershipPath,
            "{\"enabled\":true,\"roles\":[\"PARTNER_MANAGER\"]}", "\"0\"", true).statusCode());
        assertEquals(200, member.get("/partners").statusCode());
        assertEquals(403, member.get(membershipPath.substring(0, membershipPath.lastIndexOf('/'))).statusCode());

        String update = """
            {"status":"INACTIVE","legalName":"Steel & Company","contactEmail":"","registrationIdentifier":""}
            """;
        assertEquals(428, admin.send("PATCH", path, update, null, true).statusCode());
        var updated = member.send("PATCH", path, update, version, true);
        assertEquals(200, updated.statusCode(), updated.body());
        assertEquals(412, admin.send("PATCH", path, update, version, true).statusCode());
        var saved = body(admin.get(path));
        assertEquals("INACTIVE", saved.get("status").asString());
        assertEquals("Steel & Company", saved.get("legalName").asString());
        assertTrue(saved.get("contactEmail").isNull());
        assertTrue(saved.get("registrationIdentifier").isNull());
        assertEquals(0, body(member.get(lookup)).get("total").asInt());
        assertEquals(1, body(admin.get("/partners?status=INACTIVE")).get("total").asInt());
    }

    private String projectInput(String code) {
        return json.writeValueAsString(java.util.Map.of("code", code, "name", "Site works"));
    }

    private void verifyDrafts(Browser admin, Browser editor, Browser other, String projectPath, String editorId)
        throws Exception {
        String list = projectPath + "/contracts";
        String activePartner = firstId(admin.get("/partners?status=ACTIVE"));
        String inactivePartner = firstId(admin.get("/partners?status=INACTIVE"));
        String foreignPartner = firstId(other.get("/partners"));
        String amount = "90071992547409.91";
        String draft = draftInput("steel-works", activePartner, amount);
        assertEquals(404, admin.get(list).statusCode());
        assertEquals(404, other.get(list).statusCode());
        assertEquals(404, editor.send("POST", list, draftInput("foreign", foreignPartner, amount),
            null, true).statusCode());
        assertEquals(409, editor.send("POST", list, draftInput("inactive", inactivePartner, amount),
            null, true).statusCode());
        assertEquals(400, editor.send("POST", list, draftInput("invalid-scale", activePartner, "12.001"),
            null, true).statusCode());
        assertEquals(400, editor.send("POST", list, draft.replace("\"" + amount + "\"", amount),
            null, true).statusCode());
        assertTrue(body(editor.get(list)).get("canCreate").asBoolean());

        var created = editor.send("POST", list, draft, null, true);
        assertEquals(201, created.statusCode(), created.body());
        String location = created.headers().firstValue("Location").orElseThrow().substring("/api/v1".length());
        String version = etag(created);
        assertEquals("STEEL-WORKS", body(created).get("reference").asString());
        assertEquals("DRAFT", body(created).get("status").asString());
        assertEquals(1, body(created).get("revision").asInt());
        assertEquals(amount, body(editor.get(location)).get("baseAmount").asString());
        assertEquals(409, editor.send("POST", list, draft.replace("steel-works", "STEEL-WORKS"), null, true).statusCode());
        var page = body(editor.get(list + "?size=1"));
        assertEquals(1, page.get("total").asInt());
        assertEquals(amount, page.get("items").get(0).get("baseAmount").asString());
        assertEquals(0, body(editor.get(list + "?size=1&page=1")).get("items").size());

        String update = "{\"title\":\"Structural steel works\",\"endDate\":null}";
        assertEquals(428, editor.send("PATCH", location, update, null, true).statusCode());
        var edited = editor.send("PATCH", location, update, version, true);
        assertEquals(200, edited.statusCode(), edited.body());
        assertEquals(412, editor.send("PATCH", location, update, version, true).statusCode());
        var saved = body(editor.get(location));
        assertEquals("Structural steel works", saved.get("title").asString());
        assertEquals("2026-04-01", saved.get("startDate").asString());
        assertTrue(saved.get("endDate").isNull());
        assertEquals(amount, saved.get("baseAmount").asString());
        assertEquals(activePartner, saved.get("partner").get("id").asString());
        assertEquals(404, other.get(location).statusCode());

        String adminId = body(admin.get("/auth/me")).get("id").asString();
        String assignments = """
            {"assignments":[{"userId":"%s","roles":["PROJECT_VIEWER"]},{"userId":"%s","roles":["CONTRACT_EDITOR"]}]}
            """.formatted(adminId, editorId);
        assertEquals(200, admin.send("PUT", projectPath + "/members", assignments,
            etag(admin.get(projectPath)), true).statusCode());
        assertFalse(body(admin.get(list)).get("canCreate").asBoolean());
        assertFalse(body(admin.get(location)).get("canEdit").asBoolean());
        assertEquals(403, admin.send("POST", list, draft, null, true).statusCode());
        assertEquals(403, admin.send("PATCH", location, update, etag(edited), true).statusCode());

        var second = admin.send("POST", "/projects", projectInput("SECOND"), null, true);
        assertEquals(201, second.statusCode(), second.body());
        String secondPath = second.headers().firstValue("Location").orElseThrow().substring("/api/v1".length());
        assertEquals(200, admin.send("PUT", secondPath + "/members", assignments, etag(second), true).statusCode());
        assertEquals(404, editor.get(secondPath + "/contracts/" + saved.get("id").asString()).statusCode());
        assertEquals(201, editor.send("POST", secondPath + "/contracts", draft, null, true).statusCode());

        String partnerPath = "/partners/" + activePartner;
        assertEquals(200, admin.send("PATCH", partnerPath, "{\"status\":\"INACTIVE\"}",
            etag(admin.get(partnerPath)), true).statusCode());
        assertFalse(body(editor.get(location)).get("partner").get("active").asBoolean());
        assertEquals(409, editor.send("PATCH", location, update, etag(edited), true).statusCode());
        assertEquals(200, admin.send("PATCH", projectPath, "{\"status\":\"ARCHIVED\"}",
            etag(admin.get(projectPath)), true).statusCode());
        assertEquals(200, editor.get(location).statusCode());
        assertFalse(body(editor.get(list)).get("canCreate").asBoolean());
        var archived = editor.send("POST", list, draft, null, true);
        assertEquals(409, archived.statusCode());
        assertEquals("project_archived", body(archived).get("code").asString());
    }

    private String draftInput(String reference, String partner, String amount) {
        return """
            {"reference":"%s","partnerId":"%s","title":"Steel works","scopeSummary":"Supply and install steel",
             "currency":"USD","baseAmount":"%s","startDate":"2026-04-01","endDate":"2026-06-30"}
            """.formatted(reference, partner, amount);
    }

    private String firstId(HttpResponse<String> response) {
        assertEquals(200, response.statusCode(), response.body());
        return body(response).get("items").get(0).get("id").asString();
    }

    private String etag(HttpResponse<String> response) {
        return response.headers().firstValue("ETag").orElseThrow();
    }

    private JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    private String login(String email, String password) {
        return json.writeValueAsString(java.util.Map.of("email", email, "password", password));
    }

    private class Browser {
        private final HttpClient client = HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        private final String base;

        Browser(int port) {
            base = "http://localhost:" + port + "/api/v1";
        }

        void signIn(String email, String password) throws Exception {
            var response = send("POST", "/auth/login", login(email, password), null, true);
            assertEquals(204, response.statusCode(), response.body());
        }

        HttpResponse<String> get(String path) throws Exception {
            return send("GET", path, null, null, false);
        }

        HttpResponse<String> send(String method, String path, String input, String etag,
                                  boolean csrf) throws Exception {
            var request = HttpRequest.newBuilder(URI.create(base + path)).method(method,
                input == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(input));
            if (input != null) request.header("Content-Type", "application/json");
            if (etag != null) request.header("If-Match", etag);
            if (csrf) {
                JsonNode token = body(get("/auth/csrf"));
                request.header(token.get("headerName").asString(), token.get("token").asString());
            }
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
