# VPet Aviso

App Android para que el vpet casero (ESP32-C6) avise al móvil por Bluetooth, como un smartwatch.

- Se queda conectada en segundo plano (notificación fija "VPet Aviso").
- Avisa (vibración + notificación) cuando el Digimon llama (hambre, fuerza, luz), enferma o muere.
- La pantalla de la app muestra hambre, fuerza, cacas, errores y la hora del vpet.

## Compilar
- Android Studio: abrir esta carpeta → Build → Build App Bundle(s)/APK(s) → Build APK(s).
- GitHub: subir la carpeta a un repositorio; la acción "Compilar APK" deja el APK en Actions → Artifacts.

## Instalar
Copia el APK al móvil, ábrelo y permite "instalar apps desconocidas". En la app: Conectar con mi vpet,
acepta los permisos y, si el móvil cierra la app, quita la optimización de batería (botón de ajustes).
