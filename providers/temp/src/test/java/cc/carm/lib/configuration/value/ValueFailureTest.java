package cc.carm.lib.configuration.value;

import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.temp.TempConfigFactory;
import cc.carm.lib.configuration.value.standard.ConfiguredList;
import cc.carm.lib.configuration.value.standard.ConfiguredValue;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class ValueFailureTest {

    @Test
    public void rejectedWritesLeaveTheLastAcceptedValueInTheCacheAndSource() {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        List<String> failures = new ArrayList<>();
        holder.exceptionally((path, error) -> failures.add(path + " " + error.getMessage()));
        ConfiguredValue<Integer> port = ConfiguredValue.builderOf(Integer.class).fromString()
            .parse(value -> Integer.valueOf(value))
            .serialize(value -> {
                if (value == 90) throw new IllegalArgumentException("serialization failed");
                return value.toString();
            })
            .validate(value -> value > 0, "invalid port")
            .build();
        port.initialize(holder, "server.port");
        port.set(80);
        port.set(-1);
        assertEquals(Integer.valueOf(80), port.resolve());
        port.set(90);
        assertEquals(Integer.valueOf(80), port.resolve());
        assertEquals("80", holder.config().get("server.port"));
        assertEquals(Arrays.asList("server.port invalid port", "server.port serialization failed"), failures);
    }

    @Test
    public void listErrorsIdentifyTheOriginalIndexIncludingNulls() {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        List<String> failures = new ArrayList<>();
        holder.exceptionally((path, error) -> failures.add(path));
        holder.config().set("ports", Arrays.asList("80", null, "bad", "443", "bad"));
        ConfiguredList<Integer> ports = ConfiguredList.with(Integer.class).build();
        ports.initialize(holder, "ports");

        assertEquals(Arrays.asList(80, 443), ports.get());
        assertEquals(Arrays.asList("ports[2]", "ports[4]"), failures);
    }
}
