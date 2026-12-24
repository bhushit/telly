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

    @Test
    public void showsBothUnitsLocalFirst() {
        assertEquals("55°F / 13°C", new Weather.Now(55.4, true, Weather.Kind.CLOUD).tempLabel());
        assertEquals("13°C / 55°F", new Weather.Now(12.8, false, Weather.Kind.CLOUD).tempLabel());
        assertEquals("32°F / 0°C", new Weather.Now(32, true, Weather.Kind.SNOW).tempLabel());
    }
}
