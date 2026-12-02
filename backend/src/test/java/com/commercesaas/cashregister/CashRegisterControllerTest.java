package com.commercesaas.cashregister;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static com.commercesaas.cashregister.CashRegisterInputs.Input;
import static com.commercesaas.cashregister.CashRegisterService.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CashRegisterControllerTest {
    private static final Scope SCOPE = new Scope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    private static final UUID REGISTER = UUID.randomUUID();
    private static final String LIST = "/api/tenants/" + SCOPE.tenant() + "/stores/" + SCOPE.store() + "/cash-registers";
    private static final String DETAIL = LIST + "/" + REGISTER;
    private static final String TAG = "\"cr1.test\"";
    private static final String BODY = """
            {"id":"%s","code":"A1","name":"Caja Ñ 😀","state":"ACTIVE","createdAt":"2026-12-02T03:17:04.123456Z","updatedAt":"2026-12-02T03:17:04.123456Z"}
            """.formatted(REGISTER).strip();

    private final CashRegisterService service = mock(CashRegisterService.class);
    private MockMvc mvc;

    @BeforeEach
    void configure() {
        mvc = MockMvcBuilders.standaloneSetup(new CashRegisterController(service, new ObjectMapper()))
                .setControllerAdvice(new CashRegisterErrors()).build();
    }

    @Test
    void sendsExactSqlRepresentationWithEditTagOnConditionalReads() throws Exception {
        when(service.detail(SCOPE, REGISTER)).thenReturn(new Detail(BODY, TAG));
        for (var condition : new String[][] {{"If-None-Match", "\"unrelated\""}, {"If-Match", TAG}}) {
            mvc.perform(get(DETAIL).principal(SCOPE.actor()::toString).header(condition[0], condition[1]))
                    .andExpect(status().isOk())
                    .andExpect(header().string("ETag", TAG))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().bytes(BODY.getBytes(StandardCharsets.UTF_8)));
        }
        mvc.perform(get(DETAIL).principal(SCOPE.actor()::toString).header("If-None-Match", "W/" + TAG))
                .andExpect(status().isNotModified()).andExpect(header().string("ETag", TAG))
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(content().string(""));
        mvc.perform(get(DETAIL).principal(SCOPE.actor()::toString).header("If-Match", "\"unrelated\""))
                .andExpect(status().isPreconditionFailed()).andExpect(content().string(""));
        when(service.detail(SCOPE, REGISTER)).thenReturn(new Detail(BODY, null));
        mvc.perform(get(DETAIL).principal(SCOPE.actor()::toString).header("If-None-Match", TAG))
                .andExpect(status().isOk()).andExpect(header().doesNotExist("ETag"));
        when(service.detail(SCOPE, REGISTER)).thenThrow(db("P2001"));
        mvc.perform(get(DETAIL).principal(SCOPE.actor()::toString).header("If-None-Match", TAG))
                .andExpect(status().isNotFound()).andExpect(header().doesNotExist("ETag"));
    }

    @Test
    void rejectsMalformedUtf8AndJsonEscapedLoneSurrogates() throws Exception {
        when(service.create(SCOPE, Input.INVALID)).thenThrow(db("P2021"));
        byte[] wrongEncoding = "{\"code\":\"A1\",\"name\":\"\u00c3(\"}".getBytes(StandardCharsets.ISO_8859_1);
        for (byte[] content : new byte[][] {wrongEncoding,
                "{\"code\":\"A1\",\"name\":\"\\uD800\"}".getBytes(StandardCharsets.UTF_8),
                "{\"code\":\"A1\",\"name\":\"\\uDC00\"}".getBytes(StandardCharsets.UTF_8)}) {
            mvc.perform(post(LIST).principal(SCOPE.actor()::toString).contentType(MediaType.APPLICATION_JSON).content(content))
                    .andExpect(status().isBadRequest()).andExpect(content().json("{\"code\":\"INVALID_REQUEST\"}"));
        }
        verify(service, times(3)).create(SCOPE, Input.INVALID);
    }

    @Test
    void keepsDomainDenialAheadOfInputErrors() throws Exception {
        doThrow(db("P2002")).when(service).change(SCOPE, REGISTER, "", Input.INVALID);
        mvc.perform(patch(DETAIL).principal(SCOPE.actor()::toString).header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"A\",\"name\":\"B\"}"))
                .andExpect(status().isForbidden()).andExpect(content().json("{\"code\":\"FORBIDDEN\"}"));
        doThrow(db("P2001")).when(service).change(SCOPE, REGISTER, null, Input.UNSUPPORTED);
        mvc.perform(patch(DETAIL).principal(SCOPE.actor()::toString).contentType(MediaType.TEXT_PLAIN).content("plain"))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsCreationLocationAndEquivalentReplay() throws Exception {
        when(service.create(SCOPE, new Input(" a1 ", "Caja 😀", null)))
                .thenReturn(new Created(BODY, true, REGISTER), new Created(BODY, false, REGISTER));
        String input = "{\"code\":\" a1 \",\"name\":\"Caja \\uD83D\\uDE00\"}";
        mvc.perform(post(LIST).principal(SCOPE.actor()::toString).contentType(MediaType.APPLICATION_JSON).content(input))
                .andExpect(status().isCreated()).andExpect(header().string("Location", DETAIL));
        mvc.perform(post(LIST).principal(SCOPE.actor()::toString).contentType(MediaType.APPLICATION_JSON).content(input))
                .andExpect(status().isOk()).andExpect(header().doesNotExist("Location"));
    }

    @Test
    void translatesMissingStaleAndUnsupportedCommands() throws Exception {
        var rename = new Input("RENAME", "Caja nueva", null);
        doThrow(db("P2025")).when(service).change(SCOPE, REGISTER, null, rename);
        doThrow(db("P2023")).when(service).change(SCOPE, REGISTER, TAG, rename);
        doThrow(db("P2024")).when(service).change(SCOPE, REGISTER, TAG, Input.UNSUPPORTED);
        String body = "{\"action\":\"RENAME\",\"name\":\"Caja nueva\"}";
        mvc.perform(patch(DETAIL).principal(SCOPE.actor()::toString).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(428));
        mvc.perform(patch(DETAIL).principal(SCOPE.actor()::toString).header("If-Match", TAG)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(patch(DETAIL).principal(SCOPE.actor()::toString).header("If-Match", TAG)
                        .contentType(MediaType.TEXT_PLAIN).content(body))
                .andExpect(status().isUnsupportedMediaType());
    }

    private static DataAccessResourceFailureException db(String state) {
        return new DataAccessResourceFailureException("Database response", new SQLException("Synthetic", state));
    }
}
