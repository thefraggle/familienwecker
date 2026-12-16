import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const SCRIPT_DIR = path.dirname(fileURLToPath(import.meta.url));
export const REPO_ROOT = path.resolve(SCRIPT_DIR, '..', '..');

export const ANDROID_LOCALE_TO_BASE = {
  'bn-BD': 'bn',
  'da-DK': 'da',
  'de-DE': 'de',
  'en-GB': 'en',
  'en-IN': 'en',
  'en-US': 'en',
  'es-419': 'es',
  'es-ES': 'es',
  'es-US': 'es',
  'fr-CA': 'fr',
  'fr-FR': 'fr',
  'hi-IN': 'hi',
  id: 'id',
  'it-IT': 'it',
  'ja-JP': 'ja',
  'ko-KR': 'ko',
  'mr-IN': 'mr',
  'nb-NO': 'nb',
  'nl-NL': 'nl',
  'no-NO': 'no',
  'pl-PL': 'pl',
  'pt-BR': 'pt',
  'pt-PT': 'pt',
  'ru-RU': 'ru',
  'sv-SE': 'sv',
  'tr-TR': 'tr',
  uk: 'uk',
  vi: 'vi',
  'zh-CN': 'zh-CN',
};

export const IOS_LOCALE_TO_BASE = {
  'de-DE': 'de',
  'en-US': 'en',
  'en-GB': 'en',
  'fr-FR': 'fr',
  'es-ES': 'es',
  'es-MX': 'es',
  'pt-BR': 'pt',
  'pt-PT': 'pt',
  it: 'it',
  'nl-NL': 'nl',
  ja: 'ja',
  ko: 'ko',
  'zh-Hans': 'zh-CN',
  ru: 'ru',
  tr: 'tr',
  pl: 'pl',
  sv: 'sv',
  da: 'da',
  no: 'no',
  id: 'id',
  vi: 'vi',
  hi: 'hi',
  uk: 'uk',
  'bn-BD': 'bn',
  'mr-IN': 'mr',
};

export const BASE_TO_VALUES_DIR = {
  en: 'values',
  'zh-CN': 'values-zh-rCN',
};

export const BASE_TO_BCP47 = {
  de: 'de-DE',
  en: 'en-US',
  es: 'es-ES',
  fr: 'fr-FR',
  it: 'it-IT',
  pt: 'pt-PT',
  nl: 'nl-NL',
  pl: 'pl-PL',
  sv: 'sv-SE',
  da: 'da-DK',
  no: 'nb-NO',
  nb: 'nb-NO',
  tr: 'tr-TR',
  ru: 'ru-RU',
  uk: 'uk-UA',
  ja: 'ja-JP',
  ko: 'ko-KR',
  'zh-CN': 'zh-CN',
  id: 'id-ID',
  vi: 'vi-VN',
  hi: 'hi-IN',
  mr: 'mr-IN',
  bn: 'bn-BD',
};

function decodeAndroidXmlText(raw) {
  let s = raw.trim();
  if (s.startsWith('"') && s.endsWith('"') && s.length >= 2) {
    s = s.slice(1, -1);
  }
  s = s
    .replace(/\\'/g, "'")
    .replace(/\\"/g, '"')
    .replace(/\\n/g, '\n')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'");
  return s;
}

export function formatAndroidString(template, ...args) {
  if (!template) return '';
  let text = decodeAndroidXmlText(template);
  let sequentialIdx = 0;
  // Replace positional format specifiers first (%1$s, %2$d, etc.)
  text = text.replace(/%(\d+)\$([sd])/g, (_, pos) => {
    const idx = Number(pos) - 1;
    return idx >= 0 && idx < args.length ? String(args[idx]) : '';
  });
  // Replace unnumbered format specifiers (%s, %d)
  text = text.replace(/%([sd])/g, () => {
    const val = sequentialIdx < args.length ? args[sequentialIdx] : '';
    sequentialIdx += 1;
    return String(val);
  });
  return text;
}

const stringsCache = new Map();

export function loadAndroidStrings(baseLang, repoRoot = REPO_ROOT) {
  const cacheKey = `${repoRoot}:${baseLang}`;
  if (stringsCache.has(cacheKey)) {
    return stringsCache.get(cacheKey);
  }

  const valuesDirName = BASE_TO_VALUES_DIR[baseLang] || `values-${baseLang}`;
  const xmlPath = path.join(repoRoot, 'app', 'src', 'main', 'res', valuesDirName, 'strings.xml');
  if (!fs.existsSync(xmlPath)) {
    throw new Error(`Missing strings.xml for ${baseLang}: ${xmlPath}`);
  }

  const xml = fs.readFileSync(xmlPath, 'utf8');
  const strings = {};
  const arrays = {};

  const strRe = /<string\s+name="([^"]+)"[^>]*>([\s\S]*?)<\/string>/g;
  let m;
  while ((m = strRe.exec(xml)) !== null) {
    strings[m[1]] = decodeAndroidXmlText(m[2]);
  }

  const arrRe = /<string-array\s+name="([^"]+)"[^>]*>([\s\S]*?)<\/string-array>/g;
  while ((m = arrRe.exec(xml)) !== null) {
    const items = [];
    const itemRe = /<item[^>]*>([\s\S]*?)<\/item>/g;
    let im;
    while ((im = itemRe.exec(m[2])) !== null) {
      items.push(decodeAndroidXmlText(im[1]));
    }
    arrays[m[1]] = items;
  }

  const result = {
    strings,
    arrays,
    fmt: (key, ...args) => formatAndroidString(strings[key] ?? '', ...args),
  };
  stringsCache.set(cacheKey, result);
  return result;
}

export function getLocalizedWeekdays(baseLang) {
  if (baseLang === 'vi') {
    return ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];
  }
  const bcp47 = BASE_TO_BCP47[baseLang] || 'en-US';
  const fmt = new Intl.DateTimeFormat(bcp47, { weekday: 'short' });
  // 2026-12-14 is Monday
  const days = [];
  for (let i = 0; i < 7; i += 1) {
    const d = new Date(Date.UTC(2026, 11, 14 + i, 12, 0, 0));
    const label = fmt.format(d).replace(/\.$/, '');
    days.push(label.slice(0, 2).toUpperCase());
  }
  return days;
}

export function getLocalizedLongDate(baseLang, year, month, day) {
  const bcp47 = BASE_TO_BCP47[baseLang] || 'en-US';
  const d = new Date(Date.UTC(year, month - 1, day, 12, 0, 0));
  return new Intl.DateTimeFormat(bcp47, {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
  }).format(d);
}

export function getLocalizedShortDate(baseLang, year, month, day) {
  const bcp47 = BASE_TO_BCP47[baseLang] || 'en-US';
  const d = new Date(Date.UTC(year, month - 1, day, 12, 0, 0));
  return new Intl.DateTimeFormat(bcp47, {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
  }).format(d);
}

export const BASE_LANG_COPY = {
  de: {
    familyName: 'Familie Müller',
    members: ['Mama', 'Papa', 'Leo', 'Mia'],
    mondayLabel: 'Montag',
    workdaysChip: 'Mo–Fr',
    weekendChip: 'Sa–So',
    allDaysChip: 'Mo–So',
    kidsBadge: 'Ohne eigenes Handy',
    freeBadge: '100 % kostenlos · Ohne Werbung · Kein Abo',
    privacyBadge: 'DSGVO-konform · Offline bereit',
    routineLabel: 'Morgenroutine',
    slides: [
      { headline: 'Nie wieder\nBad-Stau!', subtitle: 'Smarter Morgenplan für 4 Personen – ohne Stress im Bad.' },
      { headline: 'Passend\nfür jeden', subtitle: 'Weckfenster, Baddauer und Tage im Handumdrehen kopieren.' },
      { headline: 'Bad ist frei!\nDu bist dran', subtitle: 'Ein Tipp genügt und die Familie weiß Bescheid.' },
      { headline: 'Länger\nausschlafen', subtitle: 'Urlaubsmodus pausiert alle Wecker automatisch bis zur Rückkehr.' },
      { headline: 'Blitzschnell\nvernetzt', subtitle: 'Einladungscode teilen und gemeinsam entspannt in den Tag starten.' },
      { headline: 'Guten Morgen,\nPapa!', subtitle: 'Persönliche Weckrufe mit sanftem Ton und Panda-Begleiter.' },
      { headline: 'Perfekt auch\nfür Kinder', subtitle: 'Eigene Kinderprofile verwalten – ganz ohne eigenes Smartphone.' },
      { headline: '100 % kostenlos\nohne Abo', subtitle: 'Keine Werbung, keine Paywall, volle Kontrolle für eure Familie.' },
    ],
    featureGraphic: {
      subtitle: 'Schluss mit dem Morgen-Chaos',
      desc: 'Der smarte Plan für Bad, Frühstück und entspanntes Aufstehen.',
    },
  },
  en: {
    familyName: 'The Millers',
    members: ['Mom', 'Dad', 'Leo', 'Mia'],
    mondayLabel: 'Monday',
    workdaysChip: 'Mon–Fri',
    weekendChip: 'Sat–Sun',
    allDaysChip: 'Mon–Sun',
    kidsBadge: 'No phone needed',
    freeBadge: '100% free · No ads · No subscriptions',
    privacyBadge: 'Privacy-first · Offline ready',
    routineLabel: 'Morning routine',
    slides: [
      { headline: 'No More\nMorning Chaos!', subtitle: 'Smart timeline for 4 people — zero bathroom bottlenecks.' },
      { headline: 'Tailored\nfor Everyone', subtitle: 'Set wake windows, bath times and copy schedules across days.' },
      { headline: 'Bathroom Free!\nYour Turn', subtitle: 'One tap lets the rest of the family know right away.' },
      { headline: 'Sleep In\nAutomatically', subtitle: 'Vacation mode pauses alarms until your exact return date.' },
      { headline: 'Instantly\nConnected', subtitle: 'Share your family code and wake up coordinated every morning.' },
      { headline: 'Good Morning,\nDad!', subtitle: 'Personal wake-up calls with gentle fade-in and panda mascot.' },
      { headline: 'Great for\nKids Too', subtitle: 'Manage child profiles centrally without needing their own phone.' },
      { headline: '100% Free\nNo Ads', subtitle: 'No subscriptions, no paywalls, full privacy for your family.' },
    ],
    featureGraphic: {
      subtitle: 'No More Morning Chaos',
      desc: 'The smart plan for bath, breakfast and a relaxed wake-up.',
    },
  },
  es: {
    familyName: 'Familia García',
    members: ['Mamá', 'Papá', 'Leo', 'Mia'],
    mondayLabel: 'Lunes',
    workdaysChip: 'Lun–Vie',
    weekendChip: 'Sáb–Dom',
    allDaysChip: 'Lun–Dom',
    kidsBadge: 'Sin móvil propio',
    freeBadge: '100 % gratis · Sin anuncios · Sin suscripción',
    privacyBadge: 'Privacidad · Listo sin conexión',
    routineLabel: 'Rutina de mañana',
    slides: [
      { headline: '¡Sin caos\nmatutino!', subtitle: 'Horario inteligente para 4 personas sin esperas en el baño.' },
      { headline: 'A medida\npara todos', subtitle: 'Configura ventanas de despertar y copia días al instante.' },
      { headline: '¡Baño libre!\nTe toca', subtitle: 'Un toque basta para avisar al resto de la familia.' },
      { headline: 'Duerme más\nen vacaciones', subtitle: 'El modo vacaciones pausa las alarmas hasta tu regreso.' },
      { headline: 'Conectados\nal instante', subtitle: 'Comparte el código familiar y empezad el día sin estrés.' },
      { headline: '¡Buenos días,\nPapá!', subtitle: 'Despertares personales con tono suave y mascota panda.' },
      { headline: 'Ideal también\npara niños', subtitle: 'Gestiona perfiles infantiles sin que necesiten móvil propio.' },
      { headline: '100 % gratis\ny sin anuncios', subtitle: 'Sin suscripciones ni muros de pago para toda tu familia.' },
    ],
    featureGraphic: {
      subtitle: 'Adiós al caos matutino',
      desc: 'El plan inteligente para baño, desayuno y un despertar tranquilo.',
    },
  },
  fr: {
    familyName: 'Famille Martin',
    members: ['Maman', 'Papa', 'Léo', 'Mia'],
    mondayLabel: 'Lundi',
    workdaysChip: 'Lun–Ven',
    weekendChip: 'Sam–Dim',
    allDaysChip: 'Lun–Dim',
    kidsBadge: 'Sans téléphone',
    freeBadge: '100 % gratuit · Sans pub · Sans abonnement',
    privacyBadge: 'RGPD · Fonctionne hors ligne',
    routineLabel: 'Routine du matin',
    slides: [
      { headline: 'Fini le chaos\ndu matin !', subtitle: 'Planning malin pour 4 personnes sans attente à la salle de bain.' },
      { headline: 'Adapté\nà chacun', subtitle: 'Réglez les créneaux et copiez vos jours en un geste.' },
      { headline: 'Salle de bain\nlibre !', subtitle: 'Prévenez toute la famille en un seul clic.' },
      { headline: 'Grasse matinée\nen vacances', subtitle: 'Le mode vacances met les réveils en pause jusqu’au retour.' },
      { headline: 'Connectés\nen un instant', subtitle: 'Partagez le code familial et démarrez la journée sereinement.' },
      { headline: 'Bonjour,\nPapa !', subtitle: 'Réveils personnalisés en douceur avec la mascotte panda.' },
      { headline: 'Parfait pour\nles enfants', subtitle: 'Gérez les profils des enfants même sans smartphone dédié.' },
      { headline: '100 % gratuit\nsans pub', subtitle: 'Aucun abonnement, aucune pub, contrôle total pour la famille.' },
    ],
    featureGraphic: {
      subtitle: 'Fini le chaos du matin',
      desc: 'Le planning malin pour la douche, le petit-déjeuner et un réveil serein.',
    },
  },
  it: {
    familyName: 'Famiglia Rossi',
    members: ['Mamma', 'Papà', 'Leo', 'Mia'],
    mondayLabel: 'Lunedì',
    workdaysChip: 'Lun–Ven',
    weekendChip: 'Sab–Dom',
    allDaysChip: 'Lun–Dom',
    kidsBadge: 'Senza telefono',
    freeBadge: '100% gratis · Senza pubblicità · Nessun abbonamento',
    privacyBadge: 'Privacy · Funziona offline',
    routineLabel: 'Routine mattutina',
    slides: [
      { headline: 'Basta caos\nal mattino!', subtitle: 'Piano smart per 4 persone senza file in bagno.' },
      { headline: 'Perfetto\nper tutti', subtitle: 'Imposta orari flessibili e copia i giorni in un attimo.' },
      { headline: 'Bagno libero!\nTocca a te', subtitle: 'Un tocco per avvisare subito tutta la famiglia.' },
      { headline: 'Dormi di più\nin vacanza', subtitle: 'La modalità vacanza sospende le sveglie fino al rientro.' },
      { headline: 'Connessi\nin un attimo', subtitle: 'Condividi il codice famiglia e inizia la giornata con calma.' },
      { headline: 'Buongiorno,\nPapà!', subtitle: 'Sveglie personali con suono dolce e mascotte panda.' },
      { headline: 'Ideale anche\nper i bambini', subtitle: 'Gestisci i profili dei più piccoli senza telefono proprio.' },
      { headline: '100% gratis\nsenza pubblicità', subtitle: 'Nessun abbonamento né costi nascosti per la tua famiglia.' },
    ],
    featureGraphic: {
      subtitle: 'Basta caos al mattino',
      desc: 'Il piano intelligente per bagno, colazione e risveglio sereno.',
    },
  },
  pt: {
    familyName: 'Família Silva',
    members: ['Mãe', 'Pai', 'Leo', 'Mia'],
    mondayLabel: 'Segunda',
    workdaysChip: 'Seg–Sex',
    weekendChip: 'Sáb–Dom',
    allDaysChip: 'Seg–Dom',
    kidsBadge: 'Sem celular próprio',
    freeBadge: '100% grátis · Sem anúncios · Sem assinatura',
    privacyBadge: 'Privacidade · Funciona offline',
    routineLabel: 'Rotina matinal',
    slides: [
      { headline: 'Sem caos\npela manhã!', subtitle: 'Plano inteligente para 4 pessoas sem fila no banheiro.' },
      { headline: 'Feito para\ncada um', subtitle: 'Defina horários flexíveis e copie dias com um toque.' },
      { headline: 'Banheiro livre!\nSua vez', subtitle: 'Um toque avisa o restante da família na hora.' },
      { headline: 'Durma mais\nnas férias', subtitle: 'O modo férias pausa os alarmes até a data de retorno.' },
      { headline: 'Conectados\nem instantes', subtitle: 'Compartilhe o código da família e comece o dia sem pressa.' },
      { headline: 'Bom dia,\nPai!', subtitle: 'Despertadores pessoais com som suave e mascote panda.' },
      { headline: 'Ótimo também\npara crianças', subtitle: 'Gerencie perfis infantis sem precisar de celular próprio.' },
      { headline: '100% grátis\nsem anúncios', subtitle: 'Sem assinaturas nem bloqueios para toda a sua família.' },
    ],
    featureGraphic: {
      subtitle: 'Chega de caos matinal',
      desc: 'O plano inteligente para banho, café e um despertar calmo.',
    },
  },
  nl: {
    familyName: 'Familie De Vries',
    members: ['Mama', 'Papa', 'Sem', 'Isa'],
    mondayLabel: 'Maandag',
    workdaysChip: 'Ma–Vr',
    weekendChip: 'Za–Zo',
    allDaysChip: 'Ma–Zo',
    kidsBadge: 'Zonder eigen telefoon',
    freeBadge: '100% gratis · Geen reclame · Geen abonnement',
    privacyBadge: 'Privacy-first · Offline klaar',
    routineLabel: 'Ochtendroutine',
    slides: [
      { headline: 'Nooit meer\nbadkamerfile!', subtitle: 'Slimme ochtendplanning voor 4 personen zonder haast.' },
      { headline: 'Op maat\nvoor iedereen', subtitle: 'Stel wektijden in en kopieer dagen met één tik.' },
      { headline: 'Badkamer vrij!\nJouw beurt', subtitle: 'Eén tik en het hele gezin weet dat de badkamer vrij is.' },
      { headline: 'Lekker\nuitslapen', subtitle: 'Vakantiemodus pauzeert alle wekkers tot je weer terug bent.' },
      { headline: 'Snel\nverbonden', subtitle: 'Deel de gezinscode en begin samen ontspannen aan de dag.' },
      { headline: 'Goedemorgen,\nPapa!', subtitle: 'Persoonlijke wekkers met zachte toon en pandamascotte.' },
      { headline: 'Ook ideaal\nvoor kinderen', subtitle: 'Beheer kinderprofielen centraal zonder eigen smartphone.' },
      { headline: '100% gratis\nzonder reclame', subtitle: 'Geen abonnement, geen paywall, volledige gezinsprivacy.' },
    ],
    featureGraphic: {
      subtitle: 'Geen ochtendchaos meer',
      desc: 'De slimme planning voor badkamer, ontbijt en ontspannen opstaan.',
    },
  },
  pl: {
    familyName: 'Rodzina Kowalskich',
    members: ['Mama', 'Tata', 'Leo', 'Mia'],
    mondayLabel: 'Poniedziałek',
    workdaysChip: 'Pn–Pt',
    weekendChip: 'Sb–Nd',
    allDaysChip: 'Pn–Nd',
    kidsBadge: 'Bez własnego telefonu',
    freeBadge: '100% za darmo · Bez reklam · Bez abonamentu',
    privacyBadge: 'Prywatność · Działa offline',
    routineLabel: 'Poranna rutyna',
    slides: [
      { headline: 'Koniec z kolejką\ndo łazienki!', subtitle: 'Sprytny plan poranka dla 4 osób bez pośpiechu.' },
      { headline: 'Dopasowany\ndo każdego', subtitle: 'Ustaw okna budzenia i kopiuj dni jednym kliknięciem.' },
      { headline: 'Łazienka wolna!\nTwoja kolej', subtitle: 'Jedno kliknięcie natychmiast powiadamia resztę rodziny.' },
      { headline: 'Śpij dłużej\nw urlopie', subtitle: 'Tryb urlopowy wstrzymuje budziki aż do powrotu.' },
      { headline: 'Połączeni\nw sekundę', subtitle: 'Udostępnij kod rodzinny i zacznij dzień spokojnie.' },
      { headline: 'Dzień dobry,\nTato!', subtitle: 'Osobiste budziki z łagodnym dźwiękiem i maskotką pandą.' },
      { headline: 'Świetny także\ndla dzieci', subtitle: 'Zarządzaj profilami dzieci bez własnego smartfona.' },
      { headline: '100% za darmo\nbez reklam', subtitle: 'Bez subskrypcji i ukrytych opłat dla całej rodziny.' },
    ],
    featureGraphic: {
      subtitle: 'Koniec z porannym chaosem',
      desc: 'Inteligentny plan łazienki, śniadania i spokojnej pobudki.',
    },
  },
  sv: {
    familyName: 'Familjen Lindberg',
    members: ['Mamma', 'Pappa', 'Leo', 'Mia'],
    mondayLabel: 'Måndag',
    workdaysChip: 'Mån–Fre',
    weekendChip: 'Lör–Sön',
    allDaysChip: 'Mån–Sön',
    kidsBadge: 'Utan egen mobil',
    freeBadge: '100% gratis · Ingen reklam · Inget abonnemang',
    privacyBadge: 'Integritet · Redo offline',
    routineLabel: 'Morgonrutin',
    slides: [
      { headline: 'Slut på\nbadrumskö!', subtitle: 'Smart morgonplan för 4 personer utan stress.' },
      { headline: 'Anpassad\nför alla', subtitle: 'Ställ in väckningsfönster och kopiera dagar enkelt.' },
      { headline: 'Badrummet\när ledigt!', subtitle: 'Ett tryck meddelar resten av familjen direkt.' },
      { headline: 'Sov längre\npå semestern', subtitle: 'Semesterläget pausar alla alarm tills ni är tillbaka.' },
      { headline: 'Snabbt\nanslutna', subtitle: 'Dela familjekoden och starta dagen tillsammans i lugn.' },
      { headline: 'God morgon,\nPappa!', subtitle: 'Personliga väckningar med mjuk ton och pandamaskot.' },
      { headline: 'Perfekt även\nför barn', subtitle: 'Hantera barnprofiler utan att de behöver egen telefon.' },
      { headline: '100% gratis\nutan reklam', subtitle: 'Inga prenumerationer eller betalväggar för familjen.' },
    ],
    featureGraphic: {
      subtitle: 'Slut på morgonkaoset',
      desc: 'Den smarta planen för badrum, frukost och en lugn morgon.',
    },
  },
  da: {
    familyName: 'Familien Jensen',
    members: ['Mor', 'Far', 'Leo', 'Mia'],
    mondayLabel: 'Mandag',
    workdaysChip: 'Man–Fre',
    weekendChip: 'Lør–Søn',
    allDaysChip: 'Man–Søn',
    kidsBadge: 'Uden egen mobil',
    freeBadge: '100% gratis · Ingen reklamer · Intet abonnement',
    privacyBadge: 'Privatliv · Klar offline',
    routineLabel: 'Morgenrutine',
    slides: [
      { headline: 'Slut med\nbadekø!', subtitle: 'Smart morgenplan for 4 personer uden stress.' },
      { headline: 'Tilpasset\ntil alle', subtitle: 'Indstil vækkevinduer og kopiér dage med ét tryk.' },
      { headline: 'Badet er frit!\nDin tur', subtitle: 'Ét tryk giver resten af familien besked med det samme.' },
      { headline: 'Sov længere\ni ferien', subtitle: 'Ferietilstand pauser alle alarmer til I er hjemme igen.' },
      { headline: 'Forbundet\npå et øjeblik', subtitle: 'Del familiekoden og start dagen roligt sammen.' },
      { headline: 'Godmorgen,\nFar!', subtitle: 'Personlige vækninger med blid lyd og pandamaskot.' },
      { headline: 'Også oplagt\ntil børn', subtitle: 'Styr børneprofiler centralt uden deres egen telefon.' },
      { headline: '100% gratis\nuden reklamer', subtitle: 'Ingen abonnementer eller skjulte gebyrer for familien.' },
    ],
    featureGraphic: {
      subtitle: 'Slut med morgenkaos',
      desc: 'Den smarte plan for bad, morgenmad og en rolig opvågning.',
    },
  },
  no: {
    familyName: 'Familien Hansen',
    members: ['Mamma', 'Pappa', 'Leo', 'Mia'],
    mondayLabel: 'Mandag',
    workdaysChip: 'Man–Fre',
    weekendChip: 'Lør–Søn',
    allDaysChip: 'Man–Søn',
    kidsBadge: 'Uten egen mobil',
    freeBadge: '100% gratis · Ingen reklame · Ingen abonnement',
    privacyBadge: 'Personvern · Klar offline',
    routineLabel: 'Morgenrutine',
    slides: [
      { headline: 'Slutt på\nbadekø!', subtitle: 'Smart morgenplan for 4 personer uten stress.' },
      { headline: 'Tilpasset\nfor alle', subtitle: 'Velg vekkevindu og kopier dager med ett trykk.' },
      { headline: 'Badet er ledig!\nDin tur', subtitle: 'Ett trykk varsler resten av familien umiddelbart.' },
      { headline: 'Sov lenger\ni ferien', subtitle: 'Feriemodus pauser alle alarmer til dere er tilbake.' },
      { headline: 'Koblet sammen\npå sekunder', subtitle: 'Del familiekoden og start dagen rolig sammen.' },
      { headline: 'God morgen,\nPappa!', subtitle: 'Personlige vekkinger med myk lyd og pandamaskot.' },
      { headline: 'Supert også\nfor barn', subtitle: 'Administrer barneprofiler uten at de trenger egen mobil.' },
      { headline: '100% gratis\nuten reklame', subtitle: 'Ingen abonnement eller betalingsmur for familien.' },
    ],
    featureGraphic: {
      subtitle: 'Ingen mer morgenkaos',
      desc: 'Den smarte planen for bad, frokost og en rolig start på dagen.',
    },
  },
  nb: {
    familyName: 'Familien Hansen',
    members: ['Mamma', 'Pappa', 'Leo', 'Mia'],
    mondayLabel: 'Mandag',
    workdaysChip: 'Man–Fre',
    weekendChip: 'Lør–Søn',
    allDaysChip: 'Man–Søn',
    kidsBadge: 'Uten egen mobil',
    freeBadge: '100% gratis · Ingen reklame · Ingen abonnement',
    privacyBadge: 'Personvern · Klar offline',
    routineLabel: 'Morgenrutine',
    slides: [
      { headline: 'Slutt på\nbadekø!', subtitle: 'Smart morgenplan for 4 personer uten stress.' },
      { headline: 'Tilpasset\nfor alle', subtitle: 'Velg vekkevindu og kopier dager med ett trykk.' },
      { headline: 'Badet er ledig!\nDin tur', subtitle: 'Ett trykk varsler resten av familien umiddelbart.' },
      { headline: 'Sov lenger\ni ferien', subtitle: 'Feriemodus pauser alle alarmer til dere er tilbake.' },
      { headline: 'Koblet sammen\npå sekunder', subtitle: 'Del familiekoden og start dagen rolig sammen.' },
      { headline: 'God morgen,\nPappa!', subtitle: 'Personlige vekkinger med myk lyd og pandamaskot.' },
      { headline: 'Supert også\nfor barn', subtitle: 'Administrer barneprofiler uten at de trenger egen mobil.' },
      { headline: '100% gratis\nuten reklame', subtitle: 'Ingen abonnement eller betalingsmur for familien.' },
    ],
    featureGraphic: {
      subtitle: 'Ingen mer morgenkaos',
      desc: 'Den smarte planen for bad, frokost og en rolig start på dagen.',
    },
  },
  tr: {
    familyName: 'Yılmaz Ailesi',
    members: ['Anne', 'Baba', 'Ege', 'Ela'],
    mondayLabel: 'Pazartesi',
    workdaysChip: 'Pzt–Cum',
    weekendChip: 'Cts–Paz',
    allDaysChip: 'Pzt–Paz',
    kidsBadge: 'Telefonsuz kullanım',
    freeBadge: '%100 Ücretsiz · Reklamsız · Abonelik Yok',
    privacyBadge: 'Gizlilik odaklı · Çevrimdışı hazır',
    routineLabel: 'Sabah rutini',
    slides: [
      { headline: 'Banyo sırasına\nson verin!', subtitle: '4 kişilik aile için stressiz, akıllı sabah planı.' },
      { headline: 'Herkese göre\nözel plan', subtitle: 'Uyanma aralığı seçin ve günleri tek dokunuşla kopyalayın.' },
      { headline: 'Banyo boş!\nSıra sende', subtitle: 'Tek dokunuşla tüm aileye anında haber verin.' },
      { headline: 'Tatilde rahat\nuyuyun', subtitle: 'Tatil modu dönüş tarihine kadar alarmları duraklatır.' },
      { headline: 'Anında\nbağlanın', subtitle: 'Aile kodunu paylaşın ve güne birlikte huzurla başlayın.' },
      { headline: 'Günaydın,\nBaba!', subtitle: 'Yumuşak sesli kişisel alarmlar ve sevimli panda maskotu.' },
      { headline: 'Çocuklar için\nde ideal', subtitle: 'Kendi telefonu olmayan çocuklar için profilleri yönetin.' },
      { headline: '%100 ücretsiz\nreklamsız', subtitle: 'Abonelik yok, ödeme duvarı yok, tüm aile için ücretsiz.' },
    ],
    featureGraphic: {
      subtitle: 'Sabah Kaosuna Son',
      desc: 'Banyo, kahvaltı ve rahat bir uyanış için akıllı sabah planı.',
    },
  },
  ru: {
    familyName: 'Семья Ивановых',
    members: ['Мама', 'Папа', 'Лев', 'Мия'],
    mondayLabel: 'Понедельник',
    workdaysChip: 'Пн–Пт',
    weekendChip: 'Сб–Вс',
    allDaysChip: 'Пн–Вс',
    kidsBadge: 'Без своего телефона',
    freeBadge: '100% бесплатно · Без рекламы · Без подписок',
    privacyBadge: 'Приватность · Работает офлайн',
    routineLabel: 'Утренний распорядок',
    slides: [
      { headline: 'Никаких пробок\nв ванную!', subtitle: 'Умное расписание для 4 человек без утренней спешки.' },
      { headline: 'Удобно\nдля каждого', subtitle: 'Настройте время и скопируйте график на нужные дни.' },
      { headline: 'Ванная свободна!\nТвоя очередь', subtitle: 'Одно нажатие мгновенно оповестит всю семью.' },
      { headline: 'Спите дольше\nв отпуске', subtitle: 'Режим отпуска отключит будильники до вашего возвращения.' },
      { headline: 'Быстрое\nподключение', subtitle: 'Поделитесь кодом семьи и начинайте утро спокойно.' },
      { headline: 'Доброе утро,\nПапа!', subtitle: 'Личные будильники с плавным звуком и пандой.' },
      { headline: 'Отлично\nдля детей', subtitle: 'Управляйте детскими профилями даже без смартфона.' },
      { headline: '100% бесплатно\nбез рекламы', subtitle: 'Никаких подписок и скрытых платежей для семьи.' },
    ],
    featureGraphic: {
      subtitle: 'Утро без хаоса',
      desc: 'Умный план для ванной, завтрака и спокойного пробуждения.',
    },
  },
  uk: {
    familyName: 'Родина Коваленків',
    members: ['Мама', 'Тато', 'Лев', 'Мія'],
    mondayLabel: 'Понеділок',
    workdaysChip: 'Пн–Пт',
    weekendChip: 'Сб–Нд',
    allDaysChip: 'Пн–Нд',
    kidsBadge: 'Без власного телефону',
    freeBadge: '100% безкоштовно · Без реклами · Без підписок',
    privacyBadge: 'Приватність · Працює офлайн',
    routineLabel: 'Ранкова рутина',
    slides: [
      { headline: 'Жодних черг\nу ванну!', subtitle: 'Розумний ранковий план для 4 людей без метушні.' },
      { headline: 'Зручно\nдля кожного', subtitle: 'Налаштуйте час і скопіюйте дні одним дотиком.' },
      { headline: 'Ванна вільна!\nТвоя черга', subtitle: 'Один дотик миттєво сповістить усю родину.' },
      { headline: 'Спіть довше\nу відпустці', subtitle: 'Режим відпустки ставить будильники на паузу до повернення.' },
      { headline: 'Миттєве\nпідключення', subtitle: 'Поділіться кодом родини та починайте день спокійно.' },
      { headline: 'Доброго ранку,\nТату!', subtitle: 'Особисті будильники з м’яким звуком і пандою.' },
      { headline: 'Чудово також\nдля дітей', subtitle: 'Керуйте дитячими профілями без окремого смартфона.' },
      { headline: '100% безкоштовно\nбез реклами', subtitle: 'Без підписок і платних обмежень для всієї родини.' },
    ],
    featureGraphic: {
      subtitle: 'Ранок без хаосу',
      desc: 'Розумний план для ванної, сніданку та спокійного пробудження.',
    },
  },
  ja: {
    familyName: '佐藤家',
    members: ['ママ', 'パパ', 'レオ', 'ミア'],
    mondayLabel: '月曜日',
    workdaysChip: '月〜金',
    weekendChip: '土日',
    allDaysChip: '毎日',
    kidsBadge: 'スマホ不要',
    freeBadge: '完全無料 · 広告なし · サブスクなし',
    privacyBadge: 'プライバシー重視 · オフライン対応',
    routineLabel: '朝のルーティン',
    slides: [
      { headline: '朝の洗面所\n混雑ゼロ！', subtitle: '4人家族の起床と支度をスマートに調整。' },
      { headline: 'ひとりずつ\n最適に', subtitle: '起床時間や入浴時間を設定し、曜日コピーも簡単。' },
      { headline: 'お風呂が空いた！\n次の人へ', subtitle: 'ワンタップで家族みんなにすぐ通知。' },
      { headline: '休暇中は\nゆっくり朝寝', subtitle: '休暇モードで帰宅日までアラームを自動休止。' },
      { headline: 'コード共有で\nすぐ連携', subtitle: '家族コードを共有して、穏やかな朝をスタート。' },
      { headline: 'おはよう、\nパパ！', subtitle: '優しい目覚まし音とパンダのパーソナル通知。' },
      { headline: 'お子様の管理も\nこれ1つ', subtitle: 'スマホを持たない子どもの予定もまとめて管理。' },
      { headline: '完全無料\n広告なし', subtitle: 'サブスク不要、ずっと安心して使える家族アプリ。' },
    ],
    featureGraphic: {
      subtitle: '朝の支度をスマートに',
      desc: 'お風呂・朝食・目覚めを家族全員でぴったり調整。',
    },
  },
  ko: {
    familyName: '김씨 가족',
    members: ['엄마', '아빠', '레오', '미아'],
    mondayLabel: '월요일',
    workdaysChip: '월–금',
    weekendChip: '주말',
    allDaysChip: '매일',
    kidsBadge: '휴대폰 불필요',
    freeBadge: '100% 무료 · 광고 없음 · 구독 없음',
    privacyBadge: '개인정보 보호 · 오프라인 지원',
    routineLabel: '아침 루틴',
    slides: [
      { headline: '아침 욕실\n대기 시간 끝!', subtitle: '4인 가족을 위한 스마트 아침 타임라인.' },
      { headline: '가족 모두에게\n맞춤 설정', subtitle: '기상 시간과 욕실 시간을 설정하고 요일별 복사까지.' },
      { headline: '욕실 비었어요!\n다음 차례', subtitle: '한 번의 탭으로 온 가족에게 바로 알리세요.' },
      { headline: '휴가 중엔\n늦잠 자세요', subtitle: '휴가 모드가 복귀 날짜까지 알람을 멈춰줍니다.' },
      { headline: '코드 공유로\n즉시 연결', subtitle: '가족 코드를 공유하고 여유롭게 하루를 시작하세요.' },
      { headline: '좋은 아침이에요,\n아빠!', subtitle: '부드러운 알람과 귀여운 판다 마스코트.' },
      { headline: '아이 프로필도\n간편 관리', subtitle: '스마트폰이 없는 아이의 아침 일정도 함께 관리.' },
      { headline: '100% 무료\n광고 없음', subtitle: '구독이나 결제 유도 없이 온 가족이 함께 사용.' },
    ],
    featureGraphic: {
      subtitle: '아침 준비 스트레스 끝',
      desc: '욕실, 아침 식사, 기상을 가족 모두에 맞게 조율하세요.',
    },
  },
  'zh-CN': {
    familyName: '林家',
    members: ['妈妈', '爸爸', '乐乐', '米娅'],
    mondayLabel: '星期一',
    workdaysChip: '周一至周五',
    weekendChip: '周末',
    allDaysChip: '每天',
    kidsBadge: '无需儿童手机',
    freeBadge: '100% 免费 · 无广告 · 无订阅',
    privacyBadge: '隐私保护 · 离线可用',
    routineLabel: '晨间作息',
    slides: [
      { headline: '告别清晨\n洗漱拥堵！', subtitle: '为4口之家智能规划起床与洗漱时间表。' },
      { headline: '为每位成员\n量身定制', subtitle: '灵活设置起床窗口，一键复制工作日安排。' },
      { headline: '浴室空了！\n轮到你了', subtitle: '轻点一下，立即通知下一位家人。' },
      { headline: '假期自动\n多睡一会儿', subtitle: '休假模式自动暂停闹钟，直到假期结束。' },
      { headline: '分享邀请码\n即刻同步', subtitle: '一键邀请家人加入，从容开启每一天。' },
      { headline: '早上好，\n爸爸！', subtitle: '轻柔渐响铃声搭配可爱熊猫专属提醒。' },
      { headline: '轻松管理\n孩子作息', subtitle: '孩子无需单独手机，也能在家庭计划中同步。' },
      { headline: '完全免费\n绝无广告', subtitle: '无订阅付费墙，全家人安心使用。' },
    ],
    featureGraphic: {
      subtitle: '告别清晨慌乱',
      desc: '智能协调洗漱、早餐与起床时间，让全家从容出门。',
    },
  },
  id: {
    familyName: 'Keluarga Pratama',
    members: ['Ibu', 'Ayah', 'Leo', 'Mia'],
    mondayLabel: 'Senin',
    workdaysChip: 'Sen–Jum',
    weekendChip: 'Sab–Min',
    allDaysChip: 'Semua',
    kidsBadge: 'Tanpa HP anak',
    freeBadge: '100% Gratis · Tanpa Iklan · Tanpa Langganan',
    privacyBadge: 'Jaga privasi · Siap offline',
    routineLabel: 'Rutinitas pagi',
    slides: [
      { headline: 'Bebas Antre\nKamar Mandi!', subtitle: 'Jadwal pagi pintar untuk 4 orang tanpa terburu-buru.' },
      { headline: 'Pas untuk\nSemua Orang', subtitle: 'Atur jendela bangun dan salin jadwal ke hari lain.' },
      { headline: 'Kamar Mandi\nSudah Kosong!', subtitle: 'Satu ketukan langsung memberi tahu anggota keluarga lain.' },
      { headline: 'Tidur Lebih\nLama saat Libur', subtitle: 'Mode liburan menjeda alarm otomatis hingga tanggal pulang.' },
      { headline: 'Terhubung\nSeketika', subtitle: 'Bagikan kode keluarga dan mulai pagi dengan tenang.' },
      { headline: 'Selamat Pagi,\nAyah!', subtitle: 'Panggilan bangun lembut dengan maskot panda lucu.' },
      { headline: 'Cocok Juga\nuntuk Anak', subtitle: 'Kelola profil anak tanpa perlu ponsel sendiri.' },
      { headline: '100% Gratis\nTanpa Iklan', subtitle: 'Tanpa langganan dan tanpa biaya tersembunyi.' },
    ],
    featureGraphic: {
      subtitle: 'Pagi Teratur Tanpa Ribut',
      desc: 'Rencana pintar untuk kamar mandi, sarapan, dan bangun santai.',
    },
  },
  vi: {
    familyName: 'Gia đình Nguyễn',
    members: ['Mẹ', 'Bố', 'Leo', 'Mia'],
    mondayLabel: 'Thứ Hai',
    workdaysChip: 'T2–T6',
    weekendChip: 'T7–CN',
    allDaysChip: 'Cả tuần',
    kidsBadge: 'Không cần điện thoại',
    freeBadge: 'Miễn phí 100% · Không quảng cáo · Không gói thu phí',
    privacyBadge: 'Bảo mật · Hoạt động ngoại tuyến',
    routineLabel: 'Thói quen buổi sáng',
    slides: [
      { headline: 'Không còn\nchờ nhà tắm!', subtitle: 'Lịch buổi sáng thông minh cho 4 người thật thư thái.' },
      { headline: 'Phù hợp\nvới từng người', subtitle: 'Tùy chỉnh khung giờ dậy và sao chép ngày thật nhanh.' },
      { headline: 'Nhà tắm trống!\nĐến lượt bạn', subtitle: 'Một chạm là cả nhà nhận thông báo ngay lập tức.' },
      { headline: 'Ngủ nướng\nkhi đi nghỉ', subtitle: 'Chế độ nghỉ lễ tạm dừng báo thức đến ngày trở về.' },
      { headline: 'Kết nối\nngay lập tức', subtitle: 'Chia sẻ mã gia đình để cùng khởi đầu ngày mới nhẹ nhàng.' },
      { headline: 'Chào buổi sáng,\nBố!', subtitle: 'Chuông báo thức êm dịu cùng linh vật gấu trúc dễ thương.' },
      { headline: 'Tuyệt vời\ncho cả trẻ nhỏ', subtitle: 'Quản lý lịch của bé mà không cần điện thoại riêng.' },
      { headline: 'Miễn phí 100%\nkhông quảng cáo', subtitle: 'Không gói đăng ký, bảo vệ quyền riêng tư cho cả nhà.' },
    ],
    featureGraphic: {
      subtitle: 'Sáng Thư Thái Không Vội',
      desc: 'Lịch thông minh cho nhà tắm, bữa sáng và thức dậy đúng giờ.',
    },
  },
  hi: {
    familyName: 'शर्मा परिवार',
    members: ['माँ', 'पापा', 'आरव', 'मिया'],
    mondayLabel: 'सोमवार',
    workdaysChip: 'सोम–शुक्र',
    weekendChip: 'शनि–रवि',
    allDaysChip: 'सभी दिन',
    kidsBadge: 'बच्चों के लिए बिना फोन',
    freeBadge: '100% मुफ्त · कोई विज्ञापन नहीं · कोई सब्सक्रिप्शन नहीं',
    privacyBadge: 'गोपनीयता सुरक्षित · ऑफलाइन तैयार',
    routineLabel: 'सुबह की दिनचर्या',
    slides: [
      { headline: 'बाथरूम की\nभीड़ खत्म!', subtitle: '4 सदस्यों के लिए स्मार्ट और शांत सुबह की समय-सारणी।' },
      { headline: 'हर सदस्य के\nलिए सही प्लान', subtitle: 'जागने का समय तय करें और बाकी दिनों में कॉपी करें।' },
      { headline: 'बाथरूम खाली है!\nआपकी बारी', subtitle: 'एक टैप से पूरे परिवार को तुरंत सूचना मिल जाती है।' },
      { headline: 'छुट्टियों में\nआराम से सोएं', subtitle: 'वेकेशन मोड लौटने की तारीख तक अलार्म रोक देता है।' },
      { headline: 'तुरंत जुड़ें\nएक कोड से', subtitle: 'परिवार कोड शेयर करें और बिना तनाव दिन शुरू करें।' },
      { headline: 'सुप्रभात,\nपापा!', subtitle: 'धीमी आवाज़ और प्यारे पांडा के साथ पर्सनल अलार्म।' },
      { headline: 'बच्चों के लिए\nभी बेहतरीन', subtitle: 'बिना अलग फोन के बच्चों की प्रोफाइल आसानी से संभालें।' },
      { headline: '100% मुफ्त\nबिना विज्ञापन', subtitle: 'कोई सब्सक्रिप्शन नहीं, पूरे परिवार के लिए पूरी तरह मुफ्त।' },
    ],
    featureGraphic: {
      subtitle: 'सुबह की भागदौड़ खत्म',
      desc: 'बाथरूम, नाश्ते और समय पर जागने के लिए स्मार्ट फैमिली प्लान।',
    },
  },
  mr: {
    familyName: 'कुलकर्णी कुटुंब',
    members: ['आई', 'बाबा', 'आरव', 'मिया'],
    mondayLabel: 'सोमवार',
    workdaysChip: 'सोम–शुक्र',
    weekendChip: 'शनि–रवि',
    allDaysChip: 'सर्व दिवस',
    kidsBadge: 'स्वतंत्र फोनशिवाय',
    freeBadge: '100% मोफत · जाहिराती नाहीत · सबस्क्रिप्शन नाही',
    privacyBadge: 'गोपनीयता सुरक्षित · ऑफलाइन तयार',
    routineLabel: 'सकाळची दिनचर्या',
    slides: [
      { headline: 'बाथरूमची\nगर्दी संपली!', subtitle: '4 जणांच्या कुटुंबासाठी स्मार्ट आणि शांत सकाळचे वेळापत्रक.' },
      { headline: 'प्रत्येकासाठी\nयोग्य नियोजन', subtitle: 'उठण्याची वेळ ठरवा आणि इतर दिवसांत झटपट कॉपी करा.' },
      { headline: 'बाथरूम मोकळे!\nतुमची पाळी', subtitle: 'एका टॅपमध्ये संपूर्ण कुटुंबाला लगेच कळवा.' },
      { headline: 'सुट्टीत\nनिवांत झोपा', subtitle: 'सुट्टी मोड परत येईपर्यंत सर्व अलार्म आपोआप थांबवतो.' },
      { headline: 'झटपट\nजोडले जा', subtitle: 'कुटुंब कोड शेअर करा आणि तणावाशिवाय दिवस सुरू करा.' },
      { headline: 'सुप्रभात,\nबाबा!', subtitle: 'हळुवार आवाजाचा अलार्म आणि गोंडस पांडा सोबती.' },
      { headline: 'मुलांसाठीही\nअत्यंत उपयुक्त', subtitle: 'स्वतंत्र फोन नसतानाही मुलांचे प्रोफाइल सहज सांभाळा.' },
      { headline: '100% मोफत\nजाहिरातींशिवाय', subtitle: 'कोणतेही शुल्क नाही, संपूर्ण कुटुंबासाठी सुरक्षित अ‍ॅप.' },
    ],
    featureGraphic: {
      subtitle: 'सकाळचा गोंधळ आता नाही',
      desc: 'बाथरूम, नाश्ता आणि शांत उठण्यासाठी स्मार्ट कौटुंबिक नियोजन.',
    },
  },
  bn: {
    familyName: 'রহমান পরিবার',
    members: ['মা', 'বাবা', 'আরিফ', 'মিয়া'],
    mondayLabel: 'সোমবার',
    workdaysChip: 'সোম–শুক্র',
    weekendChip: 'শনি–রবি',
    allDaysChip: 'সব দিন',
    kidsBadge: 'আলাদা ফোন ছাড়াই',
    freeBadge: '১০০% ফ্রি · বিজ্ঞাপন নেই · সাবস্ক্রিপশন নেই',
    privacyBadge: 'গোপনীয়তা সুরক্ষিত · অফলাইনে প্রস্তুত',
    routineLabel: 'সকালের রুটিন',
    slides: [
      { headline: 'বাথরুমের\nভিড় শেষ!', subtitle: '৪ জনের পরিবারের জন্য স্মার্ট ও শান্ত সকালের সময়সূচি।' },
      { headline: 'সবার জন্য\nসঠিক পরিকল্পনা', subtitle: 'ঘুম থেকে ওঠার সময় ঠিক করুন ও সহজেই কপি করুন।' },
      { headline: 'বাথরুম খালি!\nআপনার পালা', subtitle: 'একটি ট্যাপেই পুরো পরিবার সাথে সাথে জেনে যায়।' },
      { headline: 'ছুটিতে আরামে\nঘুমান', subtitle: 'ভ্যাকেশন মোড ফেরার তারিখ পর্যন্ত অ্যালার্ম বিরতি রাখে।' },
      { headline: 'দ্রুত যুক্ত\nহয়ে যান', subtitle: 'ফ্যামিলি কোড শেয়ার করে নিশ্চিন্তে দিন শুরু করুন।' },
      { headline: 'সুপ্রভাত,\nবাবা!', subtitle: 'মৃদু শব্দের অ্যালার্ম ও মিষ্টি পান্ডা মাসকট।' },
      { headline: 'শিশুদের জন্যও\nদারুণ', subtitle: 'আলাদা স্মার্টফোন ছাড়াই শিশুদের প্রোফাইল পরিচালনা করুন।' },
      { headline: '১০০% ফ্রি\nবিজ্ঞাপন ছাড়া', subtitle: 'কোনো সাবস্ক্রিপশন নেই, পুরো পরিবারের জন্য সম্পূর্ণ ফ্রি।' },
    ],
    featureGraphic: {
      subtitle: 'সকালের তাড়াহুড়ো শেষ',
      desc: 'বাথরুম, নাস্তা ও শান্তভাবে ঘুম ভাঙার স্মার্ট পারিবারিক পরিকল্পনা।',
    },
  },
};
