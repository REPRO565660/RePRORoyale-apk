package com.repro.desktop;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** Действия с файлами. Ничего не перезаписывают: при совпадении имён новый файл получает номер. */
final class FileOps {
    static File free(File dir, String name) {
        File f = new File(dir, name); String e = f.getName(), b = e; int dot = e.lastIndexOf('.'); String x = "";
        if (dot > 0) { b = e.substring(0, dot); x = e.substring(dot); }
        for (int i = 2; f.exists(); i++) f = new File(dir, b + " (" + i + ")" + x);
        return f;
    }
    static String badName(String n) {
        if (n.equals(".") || n.equals("..") || n.isEmpty()) return "Такое имя нельзя использовать";
        for (char c : "/\\:*?\"<>|".toCharArray()) if (n.indexOf(c) >= 0) return "В имени нельзя использовать знаки / \\ : * ? \" < > |"; return null;
    }
    static boolean inside(File child, File parent) throws IOException { return child.getCanonicalFile().toPath().startsWith(parent.getCanonicalFile().toPath()); }
    static void copy(File from, File to, Consumer<String> say) throws IOException {
        if (from.isDirectory()) {
            if (!to.mkdirs()) throw new IOException("Не удалось создать папку " + to.getName());
            File[] l = from.listFiles(); if (l == null) throw new IOException("Нет доступа к папке " + from.getName());
            for (File f : l) copy(f, new File(to, f.getName()), say);
        } else {
            say.accept(from.getName());
            try { java.nio.file.Files.copy(from.toPath(), to.toPath(), StandardCopyOption.COPY_ATTRIBUTES); }
            catch (UnsupportedOperationException e) { java.nio.file.Files.copy(from.toPath(), to.toPath()); }
        }
    }
    /** Возвращает итоговое место. Исходник удаляется только после полного копирования. */
    static File transfer(File from, File dir, boolean move, Consumer<String> say) throws IOException {
        if (from.isDirectory() && inside(dir, from)) throw new IOException("Нельзя поместить папку внутрь неё самой");
        if (move && from.getParentFile() != null && from.getParentFile().equals(dir)) return from;
        File to = free(dir, from.getName());
        if (move && from.renameTo(to)) return to;
        try { copy(from, to, say); } catch (IOException e) { if (to.exists()) try { delete(to); } catch (IOException ignored) { } throw e; }
        if (move) delete(from);
        return to;
    }
    static void delete(File f) throws IOException {
        // По ссылкам не ходим, иначе можно удалить то, что лежит в другом месте.
        if (f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath())) { File[] l = f.listFiles(); if (l != null) for (File c : l) delete(c); }
        if (!f.delete()) throw new IOException("Не удалось удалить " + f.getName());
    }
    static long size(File f) { if (!f.isDirectory()) return f.length(); long s = 0; File[] l = f.listFiles(); if (l != null) for (File c : l) if (!java.nio.file.Files.isSymbolicLink(c.toPath())) s += size(c); return s; }
    static void zip(List<File> src, File out, Consumer<String> say) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)))) { for (File f : src) add(z, f, f.getName(), say); }
        catch (IOException e) { out.delete(); throw e; }
    }
    private static void add(ZipOutputStream z, File f, String name, Consumer<String> say) throws IOException {
        if (f.isDirectory()) { z.putNextEntry(new ZipEntry(name + "/")); z.closeEntry(); File[] l = f.listFiles(); if (l != null) for (File c : l) add(z, c, name + "/" + c.getName(), say); }
        else { say.accept(f.getName()); z.putNextEntry(new ZipEntry(name)); java.nio.file.Files.copy(f.toPath(), z); z.closeEntry(); }
    }
    static void unzip(File zip, File dir, Consumer<String> say) throws IOException {
        if (!dir.mkdirs()) throw new IOException("Не удалось создать папку");
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            int n = 0;
            for (ZipEntry e; (e = z.getNextEntry()) != null; n++) {
                File f = new File(dir, e.getName()); if (!inside(f, dir)) throw new IOException("Архив повреждён или опасен: файл выходит за пределы папки");
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs(); say.accept(f.getName()); java.nio.file.Files.copy(z, f.toPath());
            }
            if (n == 0) throw new IOException("Это не ZIP-архив или он пуст");
        } catch (IOException | RuntimeException e) { try { delete(dir); } catch (IOException ignored) { } throw e instanceof IOException ? (IOException) e : new IOException("Архив повреждён"); }
    }
    static void find(File dir, String q, List<File> out, java.util.function.BooleanSupplier stop) {
        File[] l = dir.listFiles(); if (l == null) return;
        for (File f : l) { if (stop.getAsBoolean() || out.size() >= 500) return; if (f.getName().toLowerCase(Locale.ROOT).contains(q)) out.add(f); if (f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath())) find(f, q, out, stop); }
    }
}
