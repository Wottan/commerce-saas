package com.commercesaas.operational;

import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static com.commercesaas.operational.OperationalModels.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OperationalControllerTest {
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID STORE = UUID.randomUUID();
    private static final UUID TARGET = UUID.randomUUID();
    private static final Scope SCOPE = new Scope(ACTOR, TENANT, STORE);
    private static final String STORE_PATH = "/api/tenants/" + TENANT + "/stores/" + STORE;
    private static final String ASSIGNMENT = STORE_PATH + "/operational-assignments/" + TARGET;
    private static final String ETAG = "\"v1.example\"";
    private static final String GRANT = "{\"action\":\"ASSIGN\",\"role\":\"OPERADOR_CAJA\"}";

    private final OperationalService service = mock(OperationalService.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new OperationalController(service, new ObjectMapper()))
                .setControllerAdvice(new OperationalErrors()).build();
    }

    @Test
    void readsAbsentAssignmentAndItsStrongPrecondition() throws Exception {
        when(service.assignment(SCOPE, TARGET)).thenReturn(new AssignmentView(new Assignment(TARGET, "ABSENT", null), ETAG));

        mvc.perform(get(ASSIGNMENT).principal(ACTOR::toString))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("ETag", ETAG))
                .andExpect(content().json("{\"userId\":\"" + TARGET + "\",\"state\":\"ABSENT\",\"role\":null}"));
    }

    @Test
    void submitsExactPreconditionAndOmitsEtagOnSuccessfulWrite() throws Exception {
        mvc.perform(put(ASSIGNMENT).principal(ACTOR::toString).header("If-Match", ETAG)
                        .contentType(MediaType.APPLICATION_JSON).content(GRANT))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("ETag"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(service).change(SCOPE, TARGET, ETAG, new Command("ASSIGN", "OPERADOR_CAJA", null));
    }

    @Test
    void malformedBodyStillReachesAuthorityCheck() throws Exception {
        doThrow(databaseState("P2002")).when(service).change(SCOPE, TARGET, ETAG, Command.INVALID);

        mvc.perform(put(ASSIGNMENT).principal(ACTOR::toString).header("If-Match", ETAG)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ASSIGN\",\"action\":\"REVOKE\",\"role\":\"OPERADOR_CAJA\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().json("{\"code\":\"FORBIDDEN\"}"));
        verify(service).change(SCOPE, TARGET, ETAG, Command.INVALID);
    }

    @Test
    void distinguishesMissingStaleAndDuplicatedConditions() throws Exception {
        var command = new Command("ASSIGN", "OPERADOR_CAJA", null);
        doThrow(databaseState("P2011")).when(service).change(SCOPE, TARGET, null, command);
        doThrow(databaseState("P2012")).when(service).change(SCOPE, TARGET, ETAG, command);
        doThrow(databaseState("22023")).when(service).change(SCOPE, TARGET, "", command);

        mvc.perform(put(ASSIGNMENT).principal(ACTOR::toString).contentType(MediaType.APPLICATION_JSON).content(GRANT))
                .andExpect(status().is(428))
                .andExpect(content().json("{\"code\":\"PRECONDITION_REQUIRED\"}"));
        mvc.perform(put(ASSIGNMENT).principal(ACTOR::toString).header("If-Match", ETAG)
                        .contentType(MediaType.APPLICATION_JSON).content(GRANT))
                .andExpect(status().isPreconditionFailed())
                .andExpect(content().json("{\"code\":\"PRECONDITION_FAILED\"}"));
        mvc.perform(put(ASSIGNMENT).principal(ACTOR::toString).header("If-Match", ETAG, ETAG)
                        .contentType(MediaType.APPLICATION_JSON).content(GRANT))
                .andExpect(status().isBadRequest());
    }

    @Test
    void exposesAccessAndPagesUnderNormalRoutes() throws Exception {
        when(service.access(SCOPE)).thenReturn(new Access(STORE, "OPERADOR_CAJA"));
        when(service.assignments(SCOPE, null, 25)).thenReturn(new Page<>(List.of(), null));
        when(service.audit(SCOPE, new AuditPosition(null, null), 25)).thenReturn(new Page<>(List.of(), null));
        mvc.perform(get(STORE_PATH + "/operational-access").principal(ACTOR::toString))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.effectiveRole").value("OPERADOR_CAJA"));
        for (String path : List.of("/operational-assignments", "/operational-audit")) {
            mvc.perform(get(STORE_PATH + path).principal(ACTOR::toString))
                    .andExpect(status().isOk())
                    .andExpect(content().json("{\"items\":[],\"nextCursor\":null}"));
        }
    }

    @Test
    void roundsTripsTypedCursorWithoutCrossUsingCursorFormats() {
        OffsetDateTime time = OffsetDateTime.parse("2026-12-01T12:30:40.123456Z");
        var event = new AuditEvent(TARGET, time, "GLOBAL_USER", ACTOR, TARGET, "GRANTED", null,
                "CONFIRMED", null, "OPERADOR_CAJA");
        String auditCursor = OperationalInputs.auditCursor(event);
        String assignmentCursor = OperationalInputs.assignmentCursor(new ActiveAssignment(TARGET, "OPERADOR_CAJA"));

        assertThat(OperationalInputs.auditPosition(auditCursor)).isEqualTo(new AuditPosition(time, TARGET));
        assertThat(OperationalInputs.assignmentPosition(assignmentCursor)).isEqualTo(TARGET);
        assertThatThrownBy(() -> OperationalInputs.assignmentPosition(auditCursor))
                .isInstanceOf(OperationalErrors.InvalidRequest.class);
        assertThatThrownBy(() -> OperationalInputs.auditPosition(assignmentCursor))
                .isInstanceOf(OperationalErrors.InvalidRequest.class);
    }

    private static DataAccessResourceFailureException databaseState(String sqlState) {
        return new DataAccessResourceFailureException("database response", new SQLException("", sqlState));
    }
}