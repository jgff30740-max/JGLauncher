package net.kdt.pojavlaunch;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

public final class CustomSkinManager {
    private static final byte[] PNG_SIGNATURE = new byte[]{
            (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
    };
    private static final int MAX_SKIN_BYTES = 2 * 1024 * 1024;

    private CustomSkinManager() {}

    public static boolean hasSkin(String username) {
        return getSkinFile(username).isFile();
    }

    public static File getSkinFile(String username) {
        if (username == null || !username.matches("[A-Za-z0-9_]{3,16}")) {
            throw new IllegalArgumentException("Invalid offline account name");
        }
        return new File(new File(Tools.DIR_DATA, "skins"), username + ".png");
    }

    public static void importSkin(ContentResolver resolver, Uri uri, String username) throws IOException {
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("Unable to read the selected image");
            save(readLimited(input), username);
        }
    }

    public static void downloadSkin(String urlString, String username) throws IOException {
        URL url = new URL(urlString);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getHost() == null ||
                url.getHost().isEmpty() || url.getUserInfo() != null) {
            throw new IOException("Only direct HTTPS image URLs are supported");
        }
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "image/png");
        try {
            connection.connect();
            URL finalUrl = connection.getURL();
            if (!"https".equalsIgnoreCase(finalUrl.getProtocol())) {
                throw new IOException("Skin downloads must remain on HTTPS");
            }
            int contentLength = connection.getContentLength();
            if (contentLength > MAX_SKIN_BYTES) throw new IOException("Skin PNG is too large");
            try (InputStream input = connection.getInputStream()) {
                save(readLimited(input), username);
            }
        } finally {
            connection.disconnect();
        }
    }

    public static void removeSkin(String username) throws IOException {
        File skin = getSkinFile(username);
        if (skin.exists() && !skin.delete()) {
            throw new IOException("Could not remove the saved skin");
        }
    }

    public static Bitmap getHeadIcon(String username) {
        if (username == null || !username.matches("[A-Za-z0-9_]{3,16}")) return null;
        File skinFile = getSkinFile(username);
        if (!skinFile.isFile()) return null;
        Bitmap skin = BitmapFactory.decodeFile(skinFile.getAbsolutePath());
        if (skin == null || skin.getWidth() != 64 || (skin.getHeight() != 32 && skin.getHeight() != 64)) {
            if (skin != null) skin.recycle();
            return null;
        }
        Bitmap face = Bitmap.createBitmap(skin, 8, 8, 8, 8);
        skin.recycle();
        Bitmap scaledFace = Bitmap.createScaledBitmap(face, 32, 32, false);
        face.recycle();
        return scaledFace;
    }

    private static byte[] readLimited(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_SKIN_BYTES) throw new IOException("Skin PNG is too large");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static void save(byte[] bytes, String username) throws IOException {
        validateSkin(bytes);
        File skinFile = getSkinFile(username);
        File parent = skinFile.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Could not create the skin storage directory");
        }
        File temporary = new File(parent, skinFile.getName() + ".tmp");
        boolean saved = false;
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(bytes);
                output.getFD().sync();
            }
            if (skinFile.exists() && !skinFile.delete()) {
                throw new IOException("Could not replace the existing skin");
            }
            if (!temporary.renameTo(skinFile)) {
                throw new IOException("Could not save the skin image");
            }
            saved = true;
        } finally {
            if (!saved) temporary.delete();
        }
    }

    private static void validateSkin(byte[] bytes) throws IOException {
        if (bytes.length < PNG_SIGNATURE.length ||
                !Arrays.equals(Arrays.copyOf(bytes, PNG_SIGNATURE.length), PNG_SIGNATURE)) {
            throw new IOException("The selected file is not a PNG image");
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (options.outWidth != 64 || (options.outHeight != 32 && options.outHeight != 64)) {
            throw new IOException("Skin dimensions must be 64x32 or 64x64 pixels");
        }
    }
}
