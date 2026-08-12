package io.github.honnuanand.lakebase.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.databricks.sdk.service.database.DatabaseAPI;
import com.databricks.sdk.service.database.DatabaseCredential;
import com.databricks.sdk.service.database.GenerateDatabaseCredentialRequest;
import io.github.honnuanand.lakebase.LakebaseException;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DatabricksCredentialProviderTest {

    private static DatabaseCredential credential(String token, String expiration) {
        return new DatabaseCredential().setToken(token).setExpirationTime(expiration);
    }

    private static String inMinutes(long minutes) {
        return Instant.now().plus(Duration.ofMinutes(minutes)).toString();
    }

    @Test
    void generatesAndCachesToken() {
        DatabaseAPI api = mock(DatabaseAPI.class);
        when(api.generateDatabaseCredential(any())).thenReturn(credential("tok-1", inMinutes(60)));

        DatabricksCredentialProvider provider = new DatabricksCredentialProvider(api, "inst");

        assertEquals("tok-1", provider.getToken());
        assertEquals("tok-1", provider.getToken());
        // Second call served from cache: only one control-plane round trip.
        verify(api, times(1)).generateDatabaseCredential(any());
    }

    @Test
    void requestCarriesInstanceNameAndRequestId() {
        DatabaseAPI api = mock(DatabaseAPI.class);
        when(api.generateDatabaseCredential(any())).thenReturn(credential("tok", inMinutes(60)));

        new DatabricksCredentialProvider(api, "my-instance").getToken();

        ArgumentCaptor<GenerateDatabaseCredentialRequest> captor =
                ArgumentCaptor.forClass(GenerateDatabaseCredentialRequest.class);
        verify(api).generateDatabaseCredential(captor.capture());
        assertTrue(captor.getValue().getInstanceNames().contains("my-instance"));
        assertNotNull(captor.getValue().getRequestId());
        assertFalse(captor.getValue().getRequestId().isBlank());
    }

    @Test
    void refreshesWhenCachedTokenIsNearExpiry() {
        DatabaseAPI api = mock(DatabaseAPI.class);
        when(api.generateDatabaseCredential(any()))
                .thenReturn(credential("tok-1", inMinutes(1)))   // expires within the 5-min margin
                .thenReturn(credential("tok-2", inMinutes(60)));

        DatabricksCredentialProvider provider =
                new DatabricksCredentialProvider(api, "inst", Duration.ofMinutes(5));

        assertEquals("tok-1", provider.getToken());  // first fetch (no cache yet)
        assertEquals("tok-2", provider.getToken());  // cached token stale -> refresh
        verify(api, times(2)).generateDatabaseCredential(any());
    }

    @Test
    void emptyTokenThrows() {
        DatabaseAPI api = mock(DatabaseAPI.class);
        when(api.generateDatabaseCredential(any())).thenReturn(credential("", inMinutes(60)));

        DatabricksCredentialProvider provider = new DatabricksCredentialProvider(api, "inst");
        assertThrows(LakebaseException.class, provider::getToken);
    }

    @Test
    void apiErrorIsWrappedAsLakebaseException() {
        DatabaseAPI api = mock(DatabaseAPI.class);
        when(api.generateDatabaseCredential(any())).thenThrow(new RuntimeException("boom"));

        DatabricksCredentialProvider provider = new DatabricksCredentialProvider(api, "inst");
        LakebaseException ex = assertThrows(LakebaseException.class, provider::getToken);
        assertTrue(ex.getMessage().contains("inst"));
        assertNotNull(ex.getCause());
    }

    @Test
    void parseExpirationHandlesVariousFormats() {
        assertEquals(Instant.parse("2025-08-12T10:20:30Z"),
                DatabricksCredentialProvider.parseExpiration("2025-08-12T10:20:30Z"));
        assertEquals(Instant.parse("2025-08-12T10:20:30Z"),
                DatabricksCredentialProvider.parseExpiration("2025-08-12T10:20:30+00:00"));
        // Missing / unparseable values degrade to an assumed future expiry.
        assertTrue(DatabricksCredentialProvider.parseExpiration(null).isAfter(Instant.now()));
        assertTrue(DatabricksCredentialProvider.parseExpiration("").isAfter(Instant.now()));
        assertTrue(DatabricksCredentialProvider.parseExpiration("not-a-timestamp").isAfter(Instant.now()));
    }
}
