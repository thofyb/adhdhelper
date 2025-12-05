package adhdhelper;

import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class App {
    public static void main(String[] args) {
        // Базовый путь = корень проекта (где запускаем Gradle run)
        Path base = Paths.get("").toAbsolutePath();
        Path inputDir = base.resolve("input");
        Path outputDir = base.resolve("output");

        try {
            Path audio = firstMatching(inputDir, "*.ogg");
            Path video = firstMatching(inputDir, "*.mp4");
            if (audio == null || video == null) {
                System.err.println("Нужно положить .ogg и .mp4 в " + inputDir);
                System.exit(1);
            }
            Files.createDirectories(outputDir);
            Path output = outputDir.resolve("output.mp4");

            process(video, audio, output);
            System.out.println("Done: " + output);
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void process(Path videoPath, Path audioPath, Path outputPath) throws Exception {
        try (FFmpegFrameGrabber video = new FFmpegFrameGrabber(videoPath.toString());
             FFmpegFrameGrabber audio = new FFmpegFrameGrabber(audioPath.toString())) {

            // Не тащим аудио из видео, чтобы заменить его своим
            video.setAudioChannels(0);
            video.start();
            audio.start();

            long audioEndUs = audio.getLengthInTime(); // мкс, может быть 0 если не знает длительность
            int width = video.getImageWidth();
            int height = video.getImageHeight();
            int channels = audio.getAudioChannels() > 0 ? audio.getAudioChannels() : 2;
            double fps = video.getFrameRate() > 0 ? video.getFrameRate() : 30.0;

            try (FFmpegFrameRecorder rec = new FFmpegFrameRecorder(outputPath.toString(), width, height, channels)) {
                rec.setFormat("mp4");
                rec.setFrameRate(fps);
                rec.setVideoCodec(avcodec.AV_CODEC_ID_H264);
                rec.setAudioCodec(avcodec.AV_CODEC_ID_AAC);
                rec.setVideoOption("preset", "medium"); // медленнее, но лучше качество
                rec.setVideoOption("crf", "20"); // ниже — лучше качество/больше размер; 18–28 разумно
                rec.setAudioBitrate(128_000);
                rec.setSampleRate(audio.getSampleRate() > 0 ? audio.getSampleRate() : 44100);
                rec.start();

                Frame vf;
                while ((vf = video.grab()) != null) {
                    if (audioEndUs > 0 && video.getTimestamp() > audioEndUs) break;
                    if (vf.samples != null) continue; // пропускаем аудио из исходного видео
                    rec.setTimestamp(video.getTimestamp());
                    rec.record(vf);
                }

                rec.setTimestamp(0); // начинаем аудио с нуля
                audio.setTimestamp(0);
                Frame af;
                while ((af = audio.grab()) != null) {
                    if (audioEndUs > 0 && audio.getTimestamp() > audioEndUs) break;
                    rec.setTimestamp(audio.getTimestamp());
                    rec.recordSamples(af.samples);
                }
                rec.stop();
            }

            video.stop();
            audio.stop();
        }
    }

    private static Path firstMatching(Path dir, String glob) throws IOException {
        if (!Files.isDirectory(dir)) return null;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, glob)) {
            for (Path p : stream) {
                if (Files.isRegularFile(p)) return p.toAbsolutePath();
            }
        }
        return null;
    }
}
