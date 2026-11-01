package dev.projecty.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.*;

public final class Feed {
    public record Envelope(String payload, String signature) { }
    private record Watermark(long sequence, String hash) { }
    private final Net net;
    private final Bootstrap bootstrap;
    public Feed(Net net, Bootstrap bootstrap) { this.net = net; this.bootstrap = bootstrap; }
    public Release latest(String channel, Path state) throws Exception {
        String url = bootstrap.channels().get(channel);
        if (url == null) throw new IOException("Канал обновлений ещё не подключён издателем");
        byte[] channelBytes = verify(net.bytes(url, 1024 * 1024), bootstrap.publicKey());
        Release.Channel pointer = Json.GSON.fromJson(new String(channelBytes, StandardCharsets.UTF_8), Release.Channel.class);
        if (pointer.schema() != 1 || !channel.equals(pointer.channel()) || pointer.sequence() < 1
                || !Instant.parse(pointer.expires()).isAfter(Instant.now())
                || Instant.parse(pointer.expires()).isAfter(Instant.now().plusSeconds(32L * 86400))
                || pointer.releaseSha256() == null || !pointer.releaseSha256().matches("[a-f0-9]{64}"))
            throw new IOException("Канал недействителен или истёк");
        Path seenFile = FilesEx.safe(state, "channel-" + channel + ".json");
        Watermark seen = Files.exists(seenFile) ? Json.read(seenFile, Watermark.class) : new Watermark(0, "");
        if (pointer.sequence() < seen.sequence || (pointer.sequence() == seen.sequence && !seen.hash.equals(pointer.releaseSha256())))
            throw new IOException("Отклонён повтор старого или изменённого канала");
        byte[] payload = verify(net.bytes(pointer.releaseUrl(), 32 * 1024 * 1024), bootstrap.publicKey());
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
        if (!hash.equals(pointer.releaseSha256())) throw new IOException("Канал ссылается на другой релиз");
        Release release = Json.GSON.fromJson(new String(payload, StandardCharsets.UTF_8), Release.class);
        release.validate();
        if (release.sequence() != pointer.sequence() || !release.channel().equals(channel)) throw new IOException("Релиз не соответствует каналу");
        Json.write(seenFile, new Watermark(pointer.sequence(), hash));
        return release;
    }
    public static byte[] verify(byte[] document, String key) throws Exception {
        Envelope envelope = Json.GSON.fromJson(new String(document, StandardCharsets.UTF_8), Envelope.class);
        byte[] payload = Base64.getDecoder().decode(envelope.payload());
        PublicKey publicKey = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(key)));
        Signature signature = Signature.getInstance("Ed25519");
        signature.initVerify(publicKey); signature.update(payload);
        if (!signature.verify(Base64.getDecoder().decode(envelope.signature()))) throw new IOException("Неверная подпись издателя");
        return payload;
    }
}
