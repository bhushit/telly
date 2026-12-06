package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Locale;
import org.junit.Test;

public class WeatherTest {
    @Test
    public void mapsWmoCodesToIcons() {
        assertEquals(Weather.Kind.CLEAR, Weather.kindOf(0, true));
        assertEquals(Weather.Kind.CLEAR_NIGHT, Weather.kindOf(1, false));
        assertEquals(Weather.Kind.PARTLY, Weather.kindOf(2, true));
        assertEquals(Weather.Kind.CLOUD, Weather.kindOf(3, false));
        assertEquals(Weather.Kind.FOG, Weather.kindOf(48, true));
        assertEquals(Weather.Kind.RAIN, Weather.kindOf(61, true));
        assertEquals(Weather.Kind.RAIN, Weather.kindOf(81, true));
        assertEquals(Weather.Kind.SNOW, Weather.kindOf(73, true));
        assertEquals(Weather.Kind.SNOW, Weather.kindOf(86, true));
        assertEquals(Weather.Kind.STORM, Weather.kindOf(95, true));
    }

    @Test
    public void picksTheLocalTemperatureUnit() {
        assertTrue(Weather.usesFahrenheit(Locale.US));
        assertFalse(Weather.usesFahrenheit(Locale.UK));
        assertFalse(Weather.usesFahrenheit(Locale.GERMANY));
    }
}
