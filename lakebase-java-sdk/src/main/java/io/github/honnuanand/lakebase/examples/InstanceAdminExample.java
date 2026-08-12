package io.github.honnuanand.lakebase.examples;

import com.databricks.sdk.service.database.DatabaseInstance;
import io.github.honnuanand.lakebase.LakebaseClient;
import io.github.honnuanand.lakebase.LakebaseConfig;
import java.util.List;

/**
 * Demonstrates the instance-management side of the SDK (the Databricks control-plane
 * API), independent of any SQL connection.
 *
 * <pre>
 *   java ... InstanceAdminExample list
 *   java ... InstanceAdminExample get     &lt;instance-name&gt;
 *   java ... InstanceAdminExample create  &lt;instance-name&gt; [capacity=CU_1]
 *   java ... InstanceAdminExample delete  &lt;instance-name&gt;
 * </pre>
 */
public final class InstanceAdminExample {

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: InstanceAdminExample <list|get|create|delete> [instance-name] [capacity]");
            System.exit(2);
            return;
        }
        String command = args[0];

        // A placeholder instance name is fine for "list"; the other commands require a real one.
        String instanceName = args.length >= 2 ? args[1] : "unused";
        LakebaseConfig config = LakebaseConfig.builder().instanceName(instanceName).build();

        try (LakebaseClient client = LakebaseClient.create(config)) {
            switch (command) {
                case "list" -> {
                    List<DatabaseInstance> instances = client.listInstances();
                    System.out.printf("Found %d instance(s):%n", instances.size());
                    for (DatabaseInstance instance : instances) {
                        System.out.printf("  - %-30s state=%-12s capacity=%-6s rw=%s%n",
                                instance.getName(), instance.getState(), instance.getCapacity(),
                                instance.getReadWriteDns());
                    }
                }
                case "get" -> {
                    DatabaseInstance instance = client.getInstance();
                    System.out.println("Name:       " + instance.getName());
                    System.out.println("State:      " + instance.getState());
                    System.out.println("Capacity:   " + instance.getCapacity());
                    System.out.println("PG version: " + instance.getPgVersion());
                    System.out.println("RW DNS:     " + instance.getReadWriteDns());
                    System.out.println("RO DNS:     " + instance.getReadOnlyDns());
                }
                case "create" -> {
                    String capacity = args.length >= 3 ? args[2] : "CU_1";
                    System.out.printf("Creating instance '%s' (capacity %s); waiting until available...%n",
                            instanceName, capacity);
                    DatabaseInstance created = client.createInstanceAndWait(
                            new DatabaseInstance().setName(instanceName).setCapacity(capacity));
                    System.out.println("Created and available: " + created.getReadWriteDns());
                }
                case "delete" -> {
                    client.deleteInstance(instanceName);
                    System.out.println("Deleted instance '" + instanceName + "'.");
                }
                default -> {
                    System.err.println("Unknown command: " + command);
                    System.exit(2);
                }
            }
        }
    }

    private InstanceAdminExample() {
    }
}
