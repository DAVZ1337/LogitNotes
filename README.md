<div align="center">

[![LogitNotes para Android](docs/images/portada.png)](https://github.com/DAVZ1337/LogitNotes/releases/latest)

# LogitNotes para Android

Notas, dibujos y documentos PDF en una bóveda cifrada que no sale de tu móvil.

<a href="https://github.com/DAVZ1337/LogitNotes/releases/latest"><img src="docs/images/descargar.png" width="290" alt="Descargar para Android"></a>

Gratis y de código abierto · Android 7.0 o posterior

[Página web](https://logitnotes.pages.dev/) · [LogitNotes para Windows](https://github.com/DAVZ1337/LogitNotes-Windows) · [Discord](https://discord.gg/absdNhKpA) · [Privacidad](https://davz1337.github.io/logitnotes-privacy/)

</div>

## Un vistazo

<table>
<tr>
<td width="25%"><img src="docs/images/lista.png" alt="Pantalla principal con las carpetas"></td>
<td width="25%"><img src="docs/images/nota.png" alt="Nota con tareas y enlaces"></td>
<td width="25%"><img src="docs/images/lienzo.png" alt="Lienzo infinito con un esquema dibujado"></td>
<td width="25%"><img src="docs/images/grafo.png" alt="Grafo de notas en modo oscuro"></td>
</tr>
<tr>
<td align="center"><b>Organiza</b><br>Carpetas, etiquetas y búsqueda</td>
<td align="center"><b>Escribe</b><br>Markdown y listas de tareas</td>
<td align="center"><b>Dibuja</b><br>Un lienzo sin bordes en cada nota</td>
<td align="center"><b>Conecta</b><br>Enlaces y grafo de notas</td>
</tr>
</table>

## Por qué LogitNotes

- **No puede conectarse a internet.** La app ni siquiera pide ese permiso a Android. No hay cuentas, anuncios ni rastreadores.
- **Se abre con tu huella.** También con tu contraseña, y se bloquea sola al dejar de usarla.
- **Dibuja sin límites.** El lienzo infinito tiene boli, lápiz, subrayador y rotulador, y se exporta como imagen o PDF.
- **Trabaja con tus PDF.** Ábrelos, subráyalos, escribe encima y exporta el resultado.
- **Escanea con la cámara.** Convierte papeles en PDF, con ajustes de brillo y contraste.
- **Enlaza tus ideas.** Escribe `[[Título de la nota]]` y mira todas las conexiones en el grafo. Si cambias un título, los enlaces se actualizan.
- **Llévate tus notas.** Exporta una a `.md` o todas a ZIP, con sus adjuntos, cuando quieras.

La app está en español, inglés, francés, alemán, portugués e italiano, con modo claro y oscuro.

## Instalación

1. Descarga el `.apk` de la [última versión](https://github.com/DAVZ1337/LogitNotes/releases/latest).
2. Ábrelo. Si Android lo pide, permite instalar apps desde el navegador o el gestor de archivos.
3. Elige tu contraseña y empieza a escribir.

Descarga LogitNotes solo desde los enlaces de esta página.

> [!IMPORTANT]
> Si olvidas la contraseña, las notas no se pueden recuperar. Exporta copias de vez en cuando y guárdalas en un sitio seguro, porque no están cifradas. El ZIP incluye notas y adjuntos; los PDF y los lienzos se exportan uno a uno.

## ¿También en el PC?

[LogitNotes para Windows](https://github.com/DAVZ1337/LogitNotes-Windows) importa el ZIP que exportas desde el móvil. Cada app tiene su propia bóveda y no se sincronizan entre sí.

Si buscas algo más sencillo para el móvil, prueba [LogitNotes Lite](https://github.com/DAVZ1337/LogitNotes-Lite).

## Seguridad

- Los títulos y el contenido de las notas, los adjuntos, los PDF y los lienzos se cifran con AES-256-GCM.
- La clave se protege con tu contraseña mediante PBKDF2, y la huella usa BiometricPrompt de Android.
- Los nombres de las carpetas y las etiquetas no se cifran.
- Lo que exportas (`.md`, ZIP, PDF o imágenes) sale sin cifrar, y solo cuando tú lo pides.
- Los permisos que usa son huella, vibración y cámara. La cámara solo hace falta para escanear.

Lee la [política de privacidad](https://davz1337.github.io/logitnotes-privacy/).

## Para desarrolladores

Está hecha con Kotlin, Jetpack Compose y Material Design 3. Para compilarla hacen falta JDK 17 y el SDK de Android:

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

¿Has encontrado un fallo o tienes una idea? [Cuéntalo aquí](https://github.com/DAVZ1337/LogitNotes/issues).

## Licencia

LogitNotes para Android se distribuye bajo la [licencia MIT](LICENSE).
