package org.mixxx;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.OpenableColumns;
import android.util.Log;
import android.webkit.MimeTypeMap;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/// The storage volumes Android has mounted (internal shared storage, SD
/// cards, USB drives), for the FOLDER source of the library and the music
/// folder picker. See mixxx::androidStorageVolumes().
public class StorageHelper {
    private static final String TAG = "MixxxStorage";

    public static final String KIND_INTERNAL = "internal";
    public static final String KIND_SD = "sd";
    public static final String KIND_USB = "usb";

    /// Mixxx can read the volume
    public static final String STATE_READY = "ready";
    /// Mounted, but Mixxx has no access to all files
    public static final String STATE_NO_ACCESS = "access";
    /// Mounted, and access to all files was granted while Mixxx was running:
    /// Android only applies it to drives when the process starts
    public static final String STATE_RESTART = "restart";
    /// Mounted, but Android doesn't let Mixxx read it
    public static final String STATE_BLOCKED = "blocked";
    /// Android is checking or mounting it
    public static final String STATE_CHECKING = "checking";
    /// Android can't read its file system
    public static final String STATE_UNSUPPORTED = "unsupported";

    /// The group of the processes with access to all files (AID_EXTERNAL_STORAGE)
    private static final String EXTERNAL_STORAGE_GID = "1077";

    /// One line per volume Mixxx can read: path, name, kind (internal, sd or
    /// usb) and state, separated by tabs
    public static String[] volumes(Context context) {
        return listVolumes(context, false);
    }

    /// Like volumes(), and also the volumes that are plugged in but that
    /// Mixxx can't read, with the reason as the state (see STATE_*). The path
    /// of these may be empty.
    public static String[] allVolumes(Context context) {
        return listVolumes(context, true);
    }

    private static String[] listVolumes(Context context, boolean includeUnreadable) {
        List<String> lines = new ArrayList<>();
        try {
            StorageManager manager = context.getSystemService(StorageManager.class);
            if (manager == null) {
                return new String[0];
            }
            Set<String> seenPaths = new HashSet<>();
            for (StorageVolume volume : manager.getStorageVolumes()) {
                // Per volume: one broken volume (some OEM builds throw for
                // a half-mounted USB drive) must not hide the SD card and
                // the other volumes behind it
                try {
                    final File directory = readableDirectoryOf(volume);
                    final String state = directory != null ? STATE_READY : unreadableState(volume);
                    if (state == null || (directory == null && !includeUnreadable)) {
                        continue;
                    }
                    final String path = directory != null ? directory.getAbsolutePath() : "";
                    // Some devices list the same volume twice; a path with a
                    // tab or newline cannot be represented in the line format
                    if ((!path.isEmpty() && !seenPaths.add(path)) || path.indexOf('\t') >= 0
                            || path.indexOf('\n') >= 0 || path.indexOf('\r') >= 0) {
                        continue;
                    }
                    String name = volume.getDescription(context);
                    if (name == null) {
                        name = directory != null ? directory.getName() : "USB";
                    }
                    lines.add(path + "\t" + sanitize(name) + "\t" +
                            kindOf(volume, name) + "\t" + state);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Skipping a storage volume", e);
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to list the storage volumes", e);
        }
        return lines.toArray(new String[0]);
    }

    private static boolean isMounted(StorageVolume volume) {
        final String state = volume.getState();
        return Environment.MEDIA_MOUNTED.equals(state) ||
                Environment.MEDIA_MOUNTED_READ_ONLY.equals(state);
    }

    /// The folder Mixxx can read the volume at, or null. Besides the one
    /// Android tells, the two places where it mounts drives are tried.
    private static File readableDirectoryOf(StorageVolume volume) {
        if (!isMounted(volume)) {
            return null;
        }
        final File directory = directoryOf(volume);
        if (directory != null && readableByApps(directory)) {
            return directory;
        }
        final String uuid = volume.getUuid();
        if (volume.isPrimary() || uuid == null || uuid.isEmpty() || uuid.indexOf('/') >= 0) {
            return null;
        }
        for (String parent : new String[]{"/storage/", "/mnt/media_rw/"}) {
            final File candidate = new File(parent + uuid);
            if (readableByApps(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /// Why Mixxx can't read the volume, or null if it isn't plugged in
    private static String unreadableState(StorageVolume volume) {
        if (isMounted(volume)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                return STATE_BLOCKED;
            }
            if (!Environment.isExternalStorageManager()) {
                return STATE_NO_ACCESS;
            }
            return processHasStorageGroup() ? STATE_BLOCKED : STATE_RESTART;
        }
        final String state = volume.getState();
        if (Environment.MEDIA_CHECKING.equals(state)) {
            return STATE_CHECKING;
        }
        if (Environment.MEDIA_UNMOUNTABLE.equals(state) || Environment.MEDIA_NOFS.equals(state)) {
            return STATE_UNSUPPORTED;
        }
        return null;
    }

    private static boolean processHasStorageGroup() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("Groups:")) {
                    return Arrays.asList(line.substring("Groups:".length()).trim().split("\\s+"))
                            .contains(EXTERNAL_STORAGE_GID);
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "Unable to read the groups of the process", e);
        }
        return false;
    }

    /// Whether Android has a removable volume that it mounted for apps or is
    /// about to mount (checking it, or not checked yet), e.g. a USB drive with
    /// a partition table. Mixxx must not read such a drive itself: taking the
    /// USB device from Android makes its check (fsck) fail and the drive is
    /// never mounted. A drive Android can't mount ends as "unmountable", or
    /// has no volume at all.
    public static boolean removableVolumePending(Context context) {
        try {
            StorageManager manager = context.getSystemService(StorageManager.class);
            if (manager == null) {
                return false;
            }
            for (StorageVolume volume : manager.getStorageVolumes()) {
                if (volume.isPrimary() || !volume.isRemovable()) {
                    continue;
                }
                final String state = volume.getState();
                if (Environment.MEDIA_CHECKING.equals(state) ||
                        Environment.MEDIA_UNMOUNTED.equals(state)) {
                    return true;
                }
                // Mounted, and readable by apps (not for the system only)
                if (readableDirectoryOf(volume) != null) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to read the state of the storage volumes", e);
        }
        return false;
    }

    /// Whether Mixxx can read a volume: under /storage, where Android puts
    /// the volumes all apps use, or under /mnt/media_rw, where USB drives stay
    /// on many devices (Android only shares "adoptable" disks with all apps).
    /// Apps with access to all files can read the latter, but only from the
    /// first start after the access was granted; until then list() fails.
    private static boolean readableByApps(File directory) {
        final String path = directory.getAbsolutePath();
        return (path.startsWith("/storage/") || path.startsWith("/mnt/media_rw/")) &&
                directory.list() != null;
    }

    /// The volume name in one field of the tab-separated line
    private static String sanitize(String name) {
        return name != null
                ? name.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                : "";
    }

    private static File directoryOf(StorageVolume volume) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return volume.getDirectory();
        }
        // Android 10
        if (volume.isPrimary()) {
            return Environment.getExternalStorageDirectory();
        }
        final String uuid = volume.getUuid();
        return uuid != null ? new File("/storage/" + uuid) : null;
    }

    /// Android doesn't tell SD cards and USB drives apart, but names them
    /// e.g. "SD card" / "Tarjeta SD" and "USB drive" / "Unidad USB". A
    /// removable volume whose name doesn't say SD is taken as a USB drive.
    private static String kindOf(StorageVolume volume, String name) {
        if (volume.isPrimary() || !volume.isRemovable()) {
            return KIND_INTERNAL;
        }
        final String upper = name != null ? name.toUpperCase(Locale.ROOT) : "";
        if (upper.matches(".*\\b(MICRO)?SD\\b.*") && !upper.contains("USB")) {
            return KIND_SD;
        }
        return KIND_USB;
    }

    // [AI-GENERATED DISCLAIMER START: Autonomously generated by an AI agent]
    /// Resolves the original display filename (and extension via MIME fallback)
    /// for an Android Storage Access Framework content:// URI.
    public static String contentFileName(Context context, String uriString) {
        if (context == null || uriString == null || uriString.isEmpty()) {
            return "";
        }
        try {
            final Uri uri = Uri.parse(uriString);
            String displayName = null;
            try (Cursor cursor = context.getContentResolver().query(
                    uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    final int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) {
                        displayName = cursor.getString(idx);
                    }
                }
            }
            if (displayName == null || displayName.isEmpty()) {
                displayName = uri.getLastPathSegment();
            }
            if (displayName == null) {
                displayName = "";
            }
            if (!displayName.contains(".")) {
                final String mime = context.getContentResolver().getType(uri);
                if (mime != null) {
                    String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
                    if ((ext == null || ext.isEmpty()) && "audio/x-wav".equalsIgnoreCase(mime)) {
                        ext = "wav";
                    }
                    if (ext != null && !ext.isEmpty()) {
                        displayName = displayName + "." + ext;
                    }
                }
            }
            return displayName;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to resolve content URI filename: " + uriString, e);
            return "";
        }
    }
    // [AI-GENERATED DISCLAIMER END: Autonomously generated by an AI agent]
}
