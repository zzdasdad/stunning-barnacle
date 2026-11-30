appleroulette — ресурсы плагина AppleRoulette для ItemsAdder
==============================================================
Фишки и предмет «Стол рулетки». Саму 3D-модель стола (с анимациями вращения) плагин отдаёт BetterModel
напрямую из своего jar; ItemsAdder подхватывает её из plugins/BetterModel/build при /iazip.

ВАЖНО
- Папку создаёт и обновляет сам плагин AppleRoulette (при запуске, если ресурсы в jar изменились).
  Ручные правки будут перезаписаны: правьте генератор pack/gen в исходниках плагина.
- Предметы: appleroulette:table, appleroulette:chip_<white|red|blue|green|black|purple|gold|sapphire>,
  appleroulette:blank (невидимый предмет для слотов меню).
- Фон меню ставок — шрифт appleroulette:menu (assets/appleroulette/font/menu.json + textures/font/menu.png).
- После обновления плагин сам выполняет /iazip (config.yml плагина: resource-pack.auto-iazip).
