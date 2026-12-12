package io.github.lightjunction.cage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Only internal, validated scripts reach su. Never interpret external Intents as commands. */
final class RootShell {
    private RootShell() {}

    static String run(String script) throws IOException {
        Process process;
        try {
            process = new ProcessBuilder("su", "-c",
                    "[ \"$(id -u)\" = 0 ] || exit 126\n" + script).start();
        } catch (IOException e) {
            throw new IOException("无法调用 su。请检查工作资料的 Root 权限。", e);
        }
        try {
            process.getOutputStream().close();
            FutureTask<String> out = capture(process.getInputStream());
            FutureTask<String> err = capture(process.getErrorStream());
            if (!process.waitFor(22, TimeUnit.SECONDS)) throw new TimeoutException();
            String stdout = out.get(2, TimeUnit.SECONDS);
            String stderr = err.get(2, TimeUnit.SECONDS).trim();
            if (process.exitValue() != 0) {
                String message = stderr.isEmpty() ? stdout.trim() : stderr;
                if (message.isEmpty()) message = "请检查 Root 授权和系统支持。";
                throw new IOException("命令失败 (" + process.exitValue() + ") " +
                        message.substring(0, Math.min(320, message.length())));
            }
            return stdout;
        } catch (TimeoutException e) {
            throw new IOException("Root 请求超时，请重新核验状态。", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Root 请求已中断", e);
        } catch (ExecutionException e) {
            throw new IOException("读取 Root 执行结果失败", e);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static FutureTask<String> capture(InputStream pipe) {
        FutureTask<String> read = new FutureTask<>(() -> {
            try (InputStream stream = pipe; ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] block = new byte[4096];
                int count;
                while ((count = stream.read(block)) != -1) {
                    if (bytes.size() + count > 1024 * 1024) throw new IOException("输出过长");
                    bytes.write(block, 0, count);
                }
                return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
        });
        Thread worker = new Thread(read, "cage-shell-reader");
        worker.setDaemon(true);
        worker.start();
        return read;
    }
}
