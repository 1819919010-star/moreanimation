from pathlib import Path
import json
from PIL import Image, ImageDraw

patterns = {
    '0': ['01110','11011','11011','11011','11011','11011','01110'],
    '1': ['00110','01110','00110','00110','00110','00110','11111'],
    '2': ['11110','00011','00011','01110','11000','11000','11111'],
    '3': ['11110','00011','00011','01110','00011','00011','11110'],
    '4': ['11011','11011','11011','11111','00011','00011','00011'],
    '5': ['11111','11000','11000','11110','00011','00011','11110'],
    '6': ['01111','11000','11000','11110','11011','11011','01110'],
    '7': ['11111','00011','00110','00110','01100','01100','01100'],
    '8': ['01110','11011','11011','01110','11011','11011','01110'],
    '9': ['01110','11011','11011','01111','00011','00011','11110'],
    'S': ['01111','11000','11000','01110','00011','00011','11110'],
    'L': ['11000','11000','11000','11000','11000','11000','11111'],
    'A': ['01110','11011','11011','11111','11011','11011','11011'],
    'P': ['11110','11011','11011','11110','11000','11000','11000'],
}
rows = ['01234567', '89SLAP连抽']
atlas = Image.new('RGBA', (256, 64))
for row, characters in enumerate(rows):
    for column, character in enumerate(characters):
        glyph = Image.new('RGBA', (32, 32))
        draw = ImageDraw.Draw(glyph)
        if character in patterns:
            for y, line in enumerate(patterns[character]):
                for x, pixel in enumerate(line):
                    if pixel == '1':
                                                                                                
                        left = 3 + x * 4 + (6-y)//2
                        top = 4 + y * 4
                        draw.rectangle((left, top, left+3, top+3), fill='white')
        elif character == '连':
            for points in [[(11,5),(28,5)],[(18,2),(11,15),(28,15)],
                           [(9,21),(29,21)],[(21,8),(21,29)],
                           [(3,5),(7,8)],[(2,13),(7,13),(7,23),(3,27)],
                           [(3,27),(10,30),(29,30)]]:
                draw.line(points, fill='white', width=3)
        else: # 抽由提手旁和“由”组成，按游戏内小尺寸界面的清晰度绘制。
            for points in [[(1,10),(11,10)],[(7,3),(7,29),(3,29)],[(1,23),(11,17)],
                           [(15,10),(29,10),(29,29),(15,29),(15,10)],
                           [(15,20),(29,20)],[(22,3),(22,29)]]:
                draw.line(points, fill='white', width=3)
        atlas.alpha_composite(glyph, (column * 32, row * 32))

assets = Path(__file__).resolve().parents[2] / 'src/main/resources/assets/moreanimation'
(assets / 'textures/font').mkdir(parents=True, exist_ok=True)
(assets / 'font').mkdir(parents=True, exist_ok=True)
atlas.save(assets / 'textures/font/combo_display.png')
(assets / 'font/combo_display.json').write_text(json.dumps({'providers': [
    {'type': 'space', 'advances': {' ': 4}},
    {'type': 'bitmap', 'file': 'moreanimation:font/combo_display.png',
     'ascent': 11, 'height': 12, 'chars': rows}
]}, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
