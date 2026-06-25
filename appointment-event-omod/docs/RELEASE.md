# De OMOD releasen op GitHub

Doel: één keer in CI bouwen → een `.omod` als **GitHub Release-asset** publiceren. Beheerders
hoeven dan alleen de `.omod` te downloaden en via **Manage Modules** te uploaden (zie [INSTALL.md](INSTALL.md)).

## Hoe het werkt

De workflow [`.github/workflows/release-appointmentevent-omod.yml`](../../.github/workflows/release-appointmentevent-omod.yml):

1. Triggert op een git-tag `appointmentevent-v*`.
2. Leidt het versienummer af uit de tag en zet het in de pom's + `config.xml`.
3. Bouwt met Maven (Temurin JDK 8) → `appointmentevent-omod-<versie>.omod`.
4. Maakt een GitHub Release en hangt de `.omod` eraan (met automatische release notes).

## Releasen (de happy path)

```bash
# 1. Zorg dat alles gecommit en gepusht is op je branch/main
git add appointment-event-omod .github/workflows/release-appointmentevent-omod.yml
git commit -m "Release appointment-event OMOD v1.0.0"
git push

# 2. Tag en push de tag
git tag appointmentevent-v1.0.0
git push origin appointmentevent-v1.0.0
```

Ga naar **Actions** → de workflow draait → daarna staat onder **Releases** een release
`appointmentevent-v1.0.0` met `appointmentevent-omod-1.0.0.omod` als download.

> Vereist dat GitHub Actions aanstaat voor de repo. De workflow heeft `contents: write` om de
> release te kunnen maken (standaard `GITHUB_TOKEN`, geen extra secret nodig).

## Een release intrekken / opnieuw doen

```bash
git push --delete origin appointmentevent-v1.0.0   # tag op remote weg
git tag -d appointmentevent-v1.0.0                 # lokaal weg
# verwijder evt. de Release in de GitHub-UI, tag opnieuw
```

## Zonder CI (handmatig, met de gh CLI)

```bash
cd appointment-event-omod
mvn clean package
gh release create appointmentevent-v1.0.0 \
  omod/target/appointmentevent-omod-*.omod \
  --title "Appointment Event OMOD v1.0.0" \
  --notes "FHIR push naar de communicatiemodule via de Event-module."
```

## Voor de gebruiker (beheerder van een OpenMRS-systeem)

1. Open de **Releases**-pagina van de repo en download `appointmentevent-omod-<versie>.omod`.
2. In OpenMRS: **Administration → Manage Modules → Add or Upgrade Module** → upload het bestand.
3. Zet de twee global properties (`appointmentevent.webhookUrl`, `appointmentevent.apiKey`).

Volledige stappen + troubleshooting: [INSTALL.md](INSTALL.md).
