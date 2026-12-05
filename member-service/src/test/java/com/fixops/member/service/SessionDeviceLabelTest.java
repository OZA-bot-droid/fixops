package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;
class SessionDeviceLabelTest {
    @ParameterizedTest @CsvSource(delimiter='|', value={
        "Windows NT Chrome/130 Edg/130|Windows · Edge",
        "Windows NT Chrome/130 Safari/537|Windows · Chrome",
        "iPhone Mac OS X CriOS/130 Safari/604|iOS/iPadOS · Chrome",
        "iPad Mac OS X Safari/604|iOS/iPadOS · Safari",
        "Linux Android Chrome/130 SamsungBrowser/25|Android · Samsung Internet",
        "Macintosh Mac OS X Safari/605|macOS · Safari",
        "Linux Firefox/130|Linux · Firefox",
        "Linux Chrome/130 OPR/99|Linux · Opera"})
    void classifies(String ua,String expected){assertEquals(expected,SessionDeviceLabel.from(ua));}
    @Test void absentOrBlank(){assertEquals("Unknown",SessionDeviceLabel.from(null));assertEquals("Unknown",SessionDeviceLabel.from("   "));}
    @Test void rawInputNeverEchoed(){assertEquals("Unknown OS · Unknown browser",SessionDeviceLabel.from("<script>secret</script>"+"x".repeat(3000)));}
}
