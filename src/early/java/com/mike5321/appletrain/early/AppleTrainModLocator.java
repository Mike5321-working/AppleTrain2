package com.mike5321.appletrain.early;

import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.ILaunchContext;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFileCandidateLocator;
import net.neoforged.neoforgespi.locating.IncompatibleFileReporting;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Loads the embedded AppleTrain mod JAR when running from the packaged production single-JAR
 * (whose outer archive is claimed by ModLauncher's SERVICE layer for early display services).
 * In development runs the embedded resource is absent and {@code UserdevLocator} loads the mod
 * directly from the workspace build outputs.
 */
public final class AppleTrainModLocator implements IModFileCandidateLocator {
    public static final String EMBEDDED_MOD_RESOURCE = "/META-INF/appletrain-mod/appletrain-mod.jar";
    private static final Logger LOGGER = LoggerFactory.getLogger("AppleTrainEarlyDisplay");

    @Override
    public void findCandidates(ILaunchContext context, IDiscoveryPipeline pipeline) {
        try (InputStream stream = AppleTrainModLocator.class.getResourceAsStream(EMBEDDED_MOD_RESOURCE)) {
            if (stream == null) {
                return;
            }
            Path extracted = extractToCache(stream);
            pipeline.addPath(extracted, ModFileDiscoveryAttributes.DEFAULT, IncompatibleFileReporting.ERROR);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to extract embedded AppleTrain mod JAR", e);
        }
    }

    private static Path extractToCache(InputStream stream) throws IOException {
        Path cacheRoot = FMLPaths.JIJ_CACHEDIR.get();
        Files.createDirectories(cacheRoot);

        Path tempFile = Files.createTempFile(cacheRoot, "appletrain-mod-", ".jar.tmp");
        String sha256;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream digestStream = new DigestInputStream(stream, digest);
                 OutputStream out = Files.newOutputStream(tempFile)) {
                digestStream.transferTo(out);
            }
            sha256 = HexFormat.of().formatHex(digest.digest());

            Path targetDir = cacheRoot.resolve(sha256);
            Path targetFile = targetDir.resolve("appletrain-mod.jar");
            if (Files.isRegularFile(targetFile) && Files.size(targetFile) == Files.size(tempFile)) {
                Files.deleteIfExists(tempFile);
                return targetFile;
            }
            Files.createDirectories(targetDir);
            try {
                Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                try {
                    Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException moveFailed) {
                    if (Files.isRegularFile(targetFile) && Files.size(targetFile) == Files.size(tempFile)) {
                        Files.deleteIfExists(tempFile);
                        return targetFile;
                    }
                    throw moveFailed;
                }
            }
            LOGGER.debug("Extracted embedded AppleTrain mod JAR to {}", targetFile);
            return targetFile;
        } catch (NoSuchAlgorithmException e) {
            Files.deleteIfExists(tempFile);
            throw new IllegalStateException("SHA-256 unavailable", e);
        } catch (Throwable t) {
            Files.deleteIfExists(tempFile);
            throw t;
        }
    }

    @Override
    public String toString() {
        return "appletrain-embedded-mod";
    }
}
