package com.repro.desktop;

import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 34)
public class LogicTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private File file(File d, String n, String s) throws IOException { File f = new File(d, n); Files.write(f.toPath(), s.getBytes()); return f; }
    private String read(File f) throws IOException { return new String(Files.readAllBytes(f.toPath())); }

    @Test public void calc() {
        String[][] c = {{"2+2×2", "6"}, {"(2+2)×2", "8"}, {"0,1+0,2", "0,3"}, {"200+10%", "220"}, {"200−10%", "180"}, {"50%", "0,5"}, {"200×10%", "20"}, {"2^10", "1024"}, {"√16+1", "5"}, {"−5+3", "−2"}, {"−(5)", "−5"}, {"7÷2", "3,5"}, {"10%+5", "5,1"}, {"100+50×10%", "105"}, {"−2^2", "−4"}, {"1000000000000000×10", "1E+16"}, {"1E+16÷10", "1E+15"}};
        for (String[] x : c) assertEquals(x[0], x[1], Calc.eval(x[0]));
        for (String bad : new String[]{"5÷0", "2+", "√(−4)", "2)", "3,4,5", ""}) try { fail(bad + " = " + Calc.eval(bad)); } catch (ArithmeticException ok) { }
    }
    @Test public void address() {
        String e = "https://s/?q=";
        assertEquals("https://ya.ru", Browser.address("ya.ru", e)); assertEquals("https://пример.рф/a?b=1", Browser.address("пример.рф/a?b=1", e)); assertEquals("http://192.168.1.1/x", Browser.address("192.168.1.1/x", e));
        assertEquals("http://a.b", Browser.address("http://a.b", e)); assertTrue(Browser.address("погода завтра", e).startsWith(e)); assertTrue(Browser.address("2.5", e).startsWith(e)); assertEquals("file:///storage/a%20b.html", Browser.address("/storage/a b.html", e)); assertTrue(Browser.address("javascript:alert(1)", e).startsWith(e));
    }
    @Test public void copyKeepsBoth() throws IOException {
        File a = tmp.newFolder("a"), b = tmp.newFolder("b"), f = file(a, "t.txt", "новое"); file(b, "t.txt", "старое");
        File r = FileOps.transfer(f, b, false, s -> { }); assertEquals("t (2).txt", r.getName()); assertEquals("старое", read(new File(b, "t.txt"))); assertEquals("новое", read(r)); assertTrue(f.exists());
        FileOps.transfer(f, b, true, s -> { }); assertFalse(f.exists()); assertTrue(new File(b, "t (3).txt").exists());
    }
    @Test public void folderIntoItself() throws IOException {
        File a = tmp.newFolder("a"), in = new File(a, "in"); in.mkdir(); file(a, "x", "1");
        for (boolean mv : new boolean[]{true, false}) try { FileOps.transfer(a, in, mv, s -> { }); fail(); } catch (IOException ok) { }
        assertTrue(new File(a, "x").exists()); assertEquals(0, in.list().length);
        assertEquals(a, FileOps.transfer(a, a.getParentFile(), true, s -> { }));
    }
    @Test public void deleteDoesNotFollowLinks() throws IOException {
        File out = tmp.newFolder("out"), f = file(out, "keep", "1"), a = tmp.newFolder("a"); Files.createSymbolicLink(new File(a, "l").toPath(), out.toPath()); FileOps.delete(a); assertFalse(a.exists()); assertTrue(f.exists());
    }
    @Test public void zipRoundTrip() throws IOException {
        File a = tmp.newFolder("папка"); new File(a, "пусто").mkdir(); file(a, "я.txt", "привет"); File z = new File(tmp.getRoot(), "z.zip"); FileOps.zip(List.of(a), z, s -> { });
        File o = new File(tmp.getRoot(), "o"); FileOps.unzip(z, o, s -> { }); assertEquals("привет", read(new File(o, "папка/я.txt"))); assertTrue(new File(o, "папка/пусто").isDirectory());
    }
    @Test public void unzipRefusesEscape() throws IOException {
        File z = new File(tmp.getRoot(), "z.zip"); try (ZipOutputStream s = new ZipOutputStream(new FileOutputStream(z))) { s.putNextEntry(new ZipEntry("../evil.txt")); s.write(1); }
        File o = new File(tmp.getRoot(), "o"); try { FileOps.unzip(z, o, s -> { }); fail(); } catch (IOException | RuntimeException ok) { } assertFalse(new File(tmp.getRoot(), "evil.txt").exists());
    }
    @Test public void names() { assertNull(FileOps.badName("Отчёт 1.txt")); for (String n : new String[]{"", "..", "a/b", "a:b"}) assertNotNull(n, FileOps.badName(n)); assertEquals("jpg", U.ext("a.b.JPG")); assertEquals("", U.ext(".hidden")); assertEquals("1,5 КБ", U.size(1536)); }
}
