package io.github.honnuanand.lakebase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.databricks.sdk.WorkspaceClient;
import com.databricks.sdk.service.database.CreateDatabaseInstanceRequest;
import com.databricks.sdk.service.database.DatabaseAPI;
import com.databricks.sdk.service.database.DatabaseInstance;
import com.databricks.sdk.service.database.ListDatabaseInstancesRequest;
import com.databricks.sdk.service.iam.CurrentUserAPI;
import com.databricks.sdk.service.iam.User;
import com.databricks.sdk.support.Wait;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class LakebaseClientTest {

    private WorkspaceClient workspaceClient;
    private DatabaseAPI databaseApi;

    private LakebaseClient newClient(LakebaseConfig config) {
        workspaceClient = mock(WorkspaceClient.class);
        databaseApi = mock(DatabaseAPI.class);
        when(workspaceClient.database()).thenReturn(databaseApi);
        return LakebaseClient.create(workspaceClient, config);
    }

    @Test
    void listInstancesCollectsIterable() {
        LakebaseClient client = newClient(LakebaseConfig.builder().instanceName("i").build());
        when(databaseApi.listDatabaseInstances(any(ListDatabaseInstancesRequest.class)))
                .thenReturn(List.of(
                        new DatabaseInstance().setName("a"),
                        new DatabaseInstance().setName("b")));

        List<DatabaseInstance> got = client.listInstances();

        assertEquals(2, got.size());
        assertEquals("a", got.get(0).getName());
        assertEquals("b", got.get(1).getName());
    }

    @Test
    @SuppressWarnings("unchecked")
    void createInstanceBuildsRequestAndReturnsResponse() {
        LakebaseClient client = newClient(LakebaseConfig.builder().instanceName("i").build());
        Wait<DatabaseInstance, DatabaseInstance> wait = mock(Wait.class);
        when(wait.getResponse()).thenReturn(new DatabaseInstance().setName("new").setReadWriteDns("rw.db"));
        when(databaseApi.createDatabaseInstance(any())).thenReturn(wait);

        DatabaseInstance created = client.createInstance("new", "CU_2");

        assertEquals("new", created.getName());
        ArgumentCaptor<CreateDatabaseInstanceRequest> captor =
                ArgumentCaptor.forClass(CreateDatabaseInstanceRequest.class);
        verify(databaseApi).createDatabaseInstance(captor.capture());
        assertEquals("new", captor.getValue().getDatabaseInstance().getName());
        assertEquals("CU_2", captor.getValue().getDatabaseInstance().getCapacity());
    }

    @Test
    void resolvesHostAndUserFromControlPlane() {
        LakebaseClient client = newClient(LakebaseConfig.builder().instanceName("inst").build());
        when(databaseApi.getDatabaseInstance("inst"))
                .thenReturn(new DatabaseInstance().setName("inst").setReadWriteDns("rw.db.databricks.com"));
        CurrentUserAPI currentUser = mock(CurrentUserAPI.class);
        when(workspaceClient.currentUser()).thenReturn(currentUser);
        when(currentUser.me(any())).thenReturn(new User().setUserName("me@example.com"));

        LakebaseConfig resolved = client.resolvedConfig();

        assertEquals("rw.db.databricks.com", resolved.host());
        assertEquals("me@example.com", resolved.user());
        assertEquals("jdbc:postgresql://rw.db.databricks.com:5432/databricks_postgres", resolved.jdbcUrl());
    }

    @Test
    void resolvesReadOnlyHostWhenReadOnly() {
        LakebaseClient client = newClient(
                LakebaseConfig.builder().instanceName("inst").user("u").readOnly(true).build());
        when(databaseApi.getDatabaseInstance("inst"))
                .thenReturn(new DatabaseInstance().setReadOnlyDns("ro.db").setReadWriteDns("rw.db"));

        assertEquals("ro.db", client.resolvedConfig().host());
    }

    @Test
    void credentialProviderIsMemoized() {
        LakebaseClient client = newClient(LakebaseConfig.builder().instanceName("i").build());
        assertSame(client.credentialProvider(), client.credentialProvider());
    }

    @Test
    void controlPlaneErrorsAreWrapped() {
        LakebaseClient client = newClient(LakebaseConfig.builder().instanceName("i").build());
        when(databaseApi.getDatabaseInstance(anyString())).thenThrow(new RuntimeException("nope"));
        assertThrows(LakebaseException.class, client::getInstance);
    }
}
