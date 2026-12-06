package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.junit.Test;

public class ServiceTest {
    private static JSONArray providers(int... ids) throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < ids.length; i++) json.append(i == 0 ? "" : ",").append("{\"provider_id\":").append(ids[i]).append("}");
        return new JSONArray(json.append("]").toString());
    }

    @Test public void peacocksSecondPlanCountsAsPeacock() throws Exception {
        assertTrue(Service.PEACOCK.offeredIn(providers(387)));
        assertTrue(Service.PEACOCK.offeredIn(providers(2, 386)));
        assertFalse(Service.PEACOCK.offeredIn(providers(15)));
    }

    @Test public void findsTheServiceForAnAppPackage() {
        assertEquals(Service.HULU, Service.ofPackage("com.hulu.livingroomplus"));
        assertNull(Service.ofPackage("com.example.notaservice"));
    }
}
