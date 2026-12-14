package com.builder.htmlapp;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

/**
 * Unpacks a real Supertonic package with the same bzip2 + tar reader the app uses, and checks every
 * file against the pins in NativeTts. This is the only place the reader meets the bytes that actually
 * ship, so it is the step that proves the first-run install on the phone will land the right files.
 *
 *   java -cp <classes> com.builder.htmlapp.PackageCheck sherpa-onnx-supertonic-3-tts-int8-*.tar.bz2
 */
public class PackageCheck {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.out.println("usage: PackageCheck <package.tar.bz2>");
            System.exit(2);
        }
        File pkg = new File(args[0]);
        if (!pkg.isFile()) {
            System.out.println("FAIL: no package at " + pkg);
            System.exit(1);
        }
        Field nf = NativeTts.class.getDeclaredField("ST_FILES");
        nf.setAccessible(true);
        String[] names = (String[]) nf.get(null);
        Field sf = NativeTts.class.getDeclaredField("ST_SIZES");
        sf.setAccessible(true);
        long[] sizes = (long[]) sf.get(null);
        Field hf = NativeTts.class.getDeclaredField("ST_SHA256");
        hf.setAccessible(true);
        String[] shas = (String[]) hf.get(null);

        File out = File.createTempFile("st3pkg", "");
        out.delete();
        out.mkdirs();
        long t0 = System.currentTimeMillis();
        InputStream in = new BufferedInputStream(new FileInputStream(pkg), 1 << 16);
        try {
            NativeTts.untar(new BZip2CompressorInputStream(in), out);
        } finally {
            in.close();
        }
        System.out.println("unpacked in " + (System.currentTimeMillis() - t0) + " ms");

        File tree = NativeTts.packageRoot(out, names);
        if (tree == null) {
            System.out.println("FAIL: no directory in the package holds all seven files");
            System.exit(1);
        }
        System.out.println("tree: " + tree.getName());

        int bad = 0;
        for (int i = 0; i < names.length; i++) {
            File f = new File(tree, names[i]);
            boolean sizeOk = f.isFile() && f.length() == sizes[i];
            boolean hashOk = sizeOk && NativeTts.sha256(f).equalsIgnoreCase(shas[i]);
            System.out.println((hashOk ? "OK   " : "FAIL ") + names[i] + "  " + (f.isFile() ? f.length() : -1) + " bytes");
            if (!hashOk) { bad++; }
        }
        /* The package also carries its licence and a README; anything else is a file nobody asked for. */
        java.util.Set<String> known = new java.util.HashSet<String>(java.util.Arrays.asList(names));
        known.add("LICENSE");
        known.add("README.md");
        File[] entries = tree.listFiles();
        int unexpected = 0;
        if (entries != null) {
            for (File e : entries) {
                if (!known.contains(e.getName())) { System.out.println("unexpected entry: " + e.getName()); unexpected++; }
            }
        }
        System.out.println("entries in the package: " + (entries == null ? 0 : entries.length) + ", unexpected: " + unexpected);
        if (bad > 0 || unexpected > 0) {
            System.out.println("PACKAGE CHECK FAILED");
            System.exit(1);
        }
        System.out.println("PACKAGE CHECK OK: the reader reproduces all seven pinned files");
    }
}
