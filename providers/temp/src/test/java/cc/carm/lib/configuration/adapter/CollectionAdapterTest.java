package cc.carm.lib.configuration.adapter;

import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.temp.TempConfigFactory;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CollectionAdapterTest {

    private final ConfigurationHolder<?> holder = TempConfigFactory.create().build();

    @Test
    public void nestedSetsAreConvertedOnlyOnce() throws Exception {
        ValueType<List<Set<Integer>>> type = new ValueType<List<Set<Integer>>>() {};
        List<Set<Integer>> result = holder.deserialize(type,
            Arrays.asList(Arrays.asList("1", "1", 2, null), null, Collections.emptyList()));

        assertEquals(Arrays.asList(new HashSet<>(Arrays.asList(1, 2)), Collections.emptySet()), result);
        result.add(Collections.singleton(3));
        assertEquals(3, result.size());
    }

    @Test
    public void listConversionRetainsOrderAndMutableResults() throws Exception {
        ValueType<List<Integer>> type = ValueType.ofList(Integer.class);
        List<Integer> single = holder.deserialize(type, "3");
        single.add(4);
        assertEquals(Arrays.asList(3, 4), single);
        List<Integer> empty = holder.deserialize(type, Collections.emptyList());
        assertTrue(empty.add(5));

        List<List<Integer>> nested = holder.deserialize(ValueType.ofList(type),
            Arrays.asList(Arrays.asList("2", null, "1", "2"), 4));
        assertEquals(Arrays.asList(Arrays.asList(2, 1, 2), Collections.singletonList(4)), nested);
    }

    @Test
    public void primitiveAndReferenceArraysRoundTrip() throws Exception {
        int[] values = holder.deserialize(int[].class, new LinkedList<>(Arrays.asList("4", 2L)));
        assertArrayEquals(new int[]{4, 2}, values);
        assertEquals(Arrays.asList(4, 2), holder.serialize(values));
        assertArrayEquals(new boolean[]{true}, holder.deserialize(boolean[].class, "true"));
        assertArrayEquals(new long[0], holder.deserialize(long[].class, new ArrayList<>()));
        assertEquals(Collections.emptyList(), holder.serialize(new long[0]));

        String[] strings = holder.deserialize(String[].class, Arrays.asList(1, null, "b"));
        assertArrayEquals(new String[]{"1", null, "b"}, strings);
        assertEquals(Arrays.asList("1", null, "b"), holder.serialize(strings));
    }
}
