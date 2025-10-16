import json
from PIL import Image
import os

# Параметры
symbols_json = "chartsymbols_parsed.json"
rastersymbols_png = "rastersymbols-day.png"
output_sprite_png = "sprite.png"
output_sprite_json = "sprite.json"
icon_size = 24  # px (уточните по вашей сетке)
padding = 2     # px между иконками

# 1. Загрузка информации о символах
with open(symbols_json, "r", encoding="utf-8") as f:
    data = json.load(f)

symbols = data["symbols"]

# 2. Открываем исходный PNG
src_img = Image.open(rastersymbols_png)

# 3. Определяем сетку (по умолчанию: все иконки идут подряд, слева направо, сверху вниз)
# Если в chartsymbols_parsed.json есть координаты (x, y) — используйте их!
# Если нет — используем сетку: например, 24x24 px, 32 иконки в строке
icons_per_row = src_img.width // icon_size

# 4. Подготовка sprite sheet
total_icons = len(symbols)
sheet_cols = min(icons_per_row, total_icons)
sheet_rows = (total_icons + sheet_cols - 1) // sheet_cols
sheet_width = sheet_cols * (icon_size + padding)
sheet_height = sheet_rows * (icon_size + padding)
sprite_img = Image.new("RGBA", (sheet_width, sheet_height), (0, 0, 0, 0))
sprite_index = {}

for idx, sym in enumerate(symbols):
    # Если есть координаты — используйте их:
    # x_src, y_src = sym["x"], sym["y"]
    # icon = src_img.crop((x_src, y_src, x_src+icon_size, y_src+icon_size))
    # Если нет — используем сетку:
    grid_x = idx % icons_per_row
    grid_y = idx // icons_per_row
    x_src = grid_x * icon_size
    y_src = grid_y * icon_size
    icon = src_img.crop((x_src, y_src, x_src + icon_size, y_src + icon_size))

    # Куда вставлять в sprite sheet:
    col = idx % sheet_cols
    row = idx // sheet_cols
    x_dst = col * (icon_size + padding)
    y_dst = row * (icon_size + padding)
    sprite_img.paste(icon, (x_dst, y_dst))

    # Записываем в JSON-описатель
    sprite_index[sym["name"]] = {
        "width": icon_size,
        "height": icon_size,
        "x": x_dst,
        "y": y_dst,
        "pixelRatio": 1
    }

# 5. Сохраняем sprite sheet и JSON
sprite_img.save(output_sprite_png)
with open(output_sprite_json, "w", encoding="utf-8") as f:
    json.dump(sprite_index, f, indent=2)

print(f"Готово! Сгенерированы {output_sprite_png} и {output_sprite_json} для MapLibre GL.")