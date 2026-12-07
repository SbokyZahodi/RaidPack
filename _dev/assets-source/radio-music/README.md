# Радио убежища — музыкальные треки

Плейлист станции «Радиостанция» ( переработка из механики тайника, декабрь 2026 ).

| # | Файл ogg | Оригинал | Источник | Длительность |
|---|----------|----------|----------|--------------|
| 1 | radio_music_1.ogg | Кино — Пачка сигарет (kino_pachka_sigaret.mp3) | ruspublic.ru CDN selcdn.ru | 269.009 c |
| 2 | radio_music_2.ogg | Люмен — Три пути, альбом «Три пути» 2004 (lumen_tri_puti_b.mp3) | eu.monfons.com | 275.513 c |
| 3 | radio_music_3.ogg | Моральный кодекс — Первый снег (mkodex_pervyj_sneg.mp3, исходник AAC) | cdn-001.zzz.fm | 251.101 c |

Конвертация: ffmpeg -i <mp3> -vn -map 0:a:0 -map_metadata -1 -ac 1 -ar 44100 -c:a libvorbis -q:a 5 radio_music_N.ogg (mono, позиционное воспроизведение).

ВАЖНО (урок от 07.12.2026): исходные mp3 несут вложенную обложку альбома; без `-vn -map 0:a:0 -map_metadata -1` ffmpeg кладёт её в ogg как видеопоток Theora — игра такой файл звуком не считает и молча не проигрывает. Первый вариант треков 1–2 был именно таким, из-за чего играла только дорожка 3.
Игровые ассеты: mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/radio/music/.
Регистрация в sounds.json: radio_music_1..radio_music_3 (category music, stream true).
