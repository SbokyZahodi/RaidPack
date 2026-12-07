# Звук рейдовых событий

Текущие игровые записи создаёт `build_presentation_audio.py` из натурных
записей CC0. Синтезированных шумовых подложек, осцилляторов, радиофильтра,
искусственной реверберации и дополнительного изменения высоты мотора нет.

| Исходник | Автор и первичная страница | Применение |
| --- | --- | --- |
| `helicopter_hover.mp3` | [thegreatbelow](https://freesound.org/people/thegreatbelow/sounds/548340/) | Пролёт: реальные лопасти и двигатель |
| `fabric_flag.mp3` | [GeorgeHopkins](https://freesound.org/people/GeorgeHopkins/sounds/448975/) | Шелест и опадание купола |
| `damped_thud.mp3` | [IENBA](https://freesound.org/people/IENBA/sounds/648959/) | Глухой удар груза |
| `metal_drop.mp3` | [SamsterBirdies](https://freesound.org/people/SamsterBirdies/sounds/587442/) | Тихий отклик металлической рамы |
| `geared_motor.mp3` | [lorefold](https://freesound.org/people/lorefold/sounds/607310/) | Работа, запуск и реальный выбег мотора |
| `power_breaker.mp3` | [jessepash](https://freesound.org/people/jessepash/sounds/139970/) | Включение силового выключателя |
| `circuit_breaker.mp3` | [V0iDin6](https://freesound.org/people/V0iDin6/sounds/829850/) | Короткие переключения и отключение |

Автор `geared_motor` записал бытовой KitchenAid и понизил запись для
имитации крупного привода. Этот исходный характер сохранён; вторичного
понижения или искусственных частот при обработке нет. Это исходный фоли
для игрового аппарата, а не документальная запись промышленной установки.

`sources-recorded/` содержит неизменённые публичные HQ-превью Freesound:
оригинальные WAV требуют входа в аккаунт. `sources.json` фиксирует авторов,
страницы, URL загрузки, CC0-1.0 и SHA-256. Использованные фрагменты и реальные
уровни экспорта находятся в `presentation-audio.json`.

```powershell
py -3 _dev/assets-source/audio/raid-events/fetch_recorded_sources.py
py -3 _dev/assets-source/audio/raid-events/build_presentation_audio.py --ffmpeg <path-to-ffmpeg>
py -3 _dev/assets-source/audio/raid-events/build_audio_preview.py
```

`audio-preview.html` воспроизводит точные текущие runtime OGG. Оно не
моделирует расстояние, звуковую категорию, помещения и шейдеры игры.
Игровое качество и итоговый баланс оценивает пользователь внутри Minecraft.

Старый `generate_audio.py` — исходник предыдущего представления; он не
описывает текущую звуковую версию и может перезаписать `airdrop_land`.
После его запуска нужно повторно выполнить новый генератор.
