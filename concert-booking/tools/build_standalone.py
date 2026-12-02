"""Собирает один самодостаточный HTML-файл (стили, скрипт и шрифты внутри) из src/main/resources/web.
Запуск: python tools/build_standalone.py  ->  site/kassa.html"""
import base64, pathlib, re
root = pathlib.Path(__file__).resolve().parent.parent / 'src/main/resources/web'
html = (root / 'index.html').read_text(encoding='utf-8')
css = (root / 'app.css').read_text(encoding='utf-8')
js = (root / 'app.js').read_text(encoding='utf-8')
def font(m):
    data = base64.b64encode((root / m.group(1).lstrip('/')).read_bytes()).decode()
    return f'url("data:font/woff;base64,{data}")'
css = re.sub(r'url\("(/fonts/[^"]+)"\)', font, css)
html = html.replace('<link rel="stylesheet" href="/app.css">', '<style>\n' + css + '\n</style>')
html = html.replace('<script src="/app.js"></script>', '<script>\n' + js + '\n</script>')
out = pathlib.Path(__file__).resolve().parent.parent / 'site/kassa.html'
out.write_text(html, encoding='utf-8')
print('готово:', out, round(out.stat().st_size / 1024), 'КБ')
