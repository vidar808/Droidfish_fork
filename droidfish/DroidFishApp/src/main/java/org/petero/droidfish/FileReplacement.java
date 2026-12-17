/*
    DroidFish - An Android chess program.
    Copyright (C) 2026  DroidFish fork contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package org.petero.droidfish;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;

/** Stage a complete local file alongside its destination. Never unlink the old file first. */
public final class FileReplacement {
    private FileReplacement() { }

    public interface Writer {
        void write(OutputStream out) throws IOException;
    }

    public static void write(File target, Writer writer) throws IOException {
        target = target.getAbsoluteFile();
        File parent = target.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()))
            throw new IOException("Folder unavailable");
        boolean exists = target.exists();
        if (exists && (!target.isFile() || !target.canWrite()))
            throw new IOException("File is not writable");
        long size = target.length();
        long modified = target.lastModified();
        File tmp = File.createTempFile(".pawncraft-", ".part", parent);
        boolean committed = false;
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                writer.write(out);
                out.getFD().sync();
            }
            // Keep the final check and same-directory rename together across app writers.
            synchronized (FileReplacement.class) {
                if (Thread.currentThread().isInterrupted())
                    throw new InterruptedIOException();
                if (exists != target.exists() || size != target.length() ||
                        modified != target.lastModified() || !tmp.renameTo(target))
                    throw new IOException("Could not replace file");
                committed = true;
            }
        } finally {
            if (!committed)
                tmp.delete();
        }
    }
}
