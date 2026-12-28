package WayFarMap.io;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.MalformedJsonException;

public final class JsonFile {

    private JsonFile() {}

    public static <T> SafeFile.Loaded<T> load(File file, Gson gson, Type type) {
        return SafeFile.load(file, stream -> {
            try {
                T data = gson.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), type);
                if (data == null) throw new SafeFile.Damaged("Empty JSON file");
                return data;
            } catch (JsonSyntaxException e) {
                Throwable cause = e.getCause();
                if (cause instanceof IOException && !(cause instanceof MalformedJsonException)) {
                    throw (IOException) cause;
                }
                throw new SafeFile.Damaged(e);
            }
        });
    }

    public static void write(File file, String json) throws IOException {
        SafeFile.replace(file, out -> out.write(json.getBytes(StandardCharsets.UTF_8)));
    }
}
