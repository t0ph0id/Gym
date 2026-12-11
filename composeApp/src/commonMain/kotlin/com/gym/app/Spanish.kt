package com.gym.app

/**
 * Spanish (Spain, "tú"), keyed by the English text passed to [t]. Anything missing stays English,
 * so screens can be translated a few at a time. `{0}`, `{1}` must match the English key's.
 * Exercise names aren't translated yet.
 */
internal val SPANISH: Map<String, String> = mapOf(
    // Tabs, menus, common buttons
    "Plans" to "Planes",
    "History" to "Historial",
    "Progress" to "Progreso",
    "Saved" to "Guardados",
    "More" to "Más",
    "Gyms" to "Gimnasios",
    "Settings" to "Ajustes",
    "Back" to "Atrás",
    "Cancel" to "Cancelar",
    "Save" to "Guardar",
    "Edit" to "Editar",
    "Duplicate" to "Duplicar",
    "Share" to "Compartir",
    "Start" to "Empezar",
    "Start {0}" to "Empezar {0}",
    "Join" to "Unirme",
    "{0} is training" to "{0} está entrenando",
    "Resume" to "Continuar",
    "Undo" to "Deshacer",
    "Leave" to "Salir",
    "Off" to "No",
    "You" to "Tú",

    // Home
    "Quick start" to "Inicio rápido",
    "Your days" to "Tus días",
    "No plan" to "Sin plan",
    "Suggest" to "Sugerir",
    "For today" to "Para hoy",
    "New plan" to "Nuevo plan",
    "No plans yet" to "Aún no hay planes",
    "Make a training plan with the exercises you both do." to "Crea un plan con los ejercicios que hacéis los dos.",
    "No workouts yet" to "Aún no hay entrenamientos",
    "Finished workouts show up here." to "Aquí aparecen los entrenamientos terminados.",
    "No matches" to "Sin resultados",
    "Nothing in these workouts matches. Older ones can be loaded below." to "Nada coincide en estos entrenamientos. Abajo puedes cargar los más antiguos.",
    "Show older workouts" to "Ver entrenamientos anteriores",
    "Search workouts or exercises" to "Buscar entrenamientos o ejercicios",
    "Clear search" to "Borrar búsqueda",
    "All gyms" to "Todos los gimnasios",
    "Your workout in progress" to "Tu entrenamiento en curso",
    "Workout in progress" to "Entrenamiento en curso",
    "Finish or discard the workout in progress to start another." to "Termina o descarta el entrenamiento en curso para empezar otro.",
    "Training together" to "Entrenando juntos",
    "Waiting for your partner" to "Esperando a tu pareja",
    "Ask them to join with this code:" to "Pídele que se una con este código:",
    "Join me on Gym: sign in, choose \"Join my partner\" and enter the code {0}" to
        "Únete a mí en Gym: inicia sesión, elige \"Unirme a mi pareja\" e introduce el código {0}",
    "No exercises" to "Sin ejercicios",
    "Warm-up" to "Calentamiento",
    "Cool-down" to "Vuelta a la calma",
    "Plan options" to "Opciones del plan",
    "Just me" to "Solo yo",
    "This week: {0} · last 8 weeks: {1}" to "Esta semana: {0} · últimas 8 semanas: {1}",
    "1 workout" to "1 entrenamiento",
    "{0} workouts" to "{0} entrenamientos",
    "M T W T F S S" to "L M X J V S D",

    // Your days, starting a workout
    "Your days, in the order Suggest would pick them: least trained and rested first. Pick where you are, and it starts with what you did there last time." to
        "Tus días, en el orden en que los elegiría Sugerir: primero lo menos entrenado y descansado. Elige dónde estás y empieza con lo que hiciste allí la última vez.",
    "Empty workout" to "Entrenamiento vacío",
    "least trained" to "lo menos entrenado",
    "{0} trained {1}" to "{0}: entrenado {1}",
    "{0} resting" to "{0}: en descanso",
    "today" to "hoy",
    "yesterday" to "ayer",
    "{0} days ago" to "hace {0} días",
    "Who's training?" to "¿Quién entrena?",
    "Where are you training?" to "¿Dónde entrenas?",
    "Just me adds only your sets. {0} can still join later from the home screen." to
        "Con «Solo yo» solo se añaden tus series. {0} puede unirse después desde la pantalla de inicio.",

    // Muscles
    "Chest" to "Pecho",
    "muscle:Back" to "Espalda",
    "Shoulders" to "Hombros",
    "Biceps" to "Bíceps",
    "Triceps" to "Tríceps",
    "Legs" to "Piernas",
    "Glutes" to "Glúteos",
    "Core" to "Core",
    "Full body & cardio" to "Cuerpo completo y cardio",
    "Other" to "Otros",

    // Settings
    "First name" to "Nombre",
    "Signed in with Google as {0}" to "Sesión iniciada con Google como {0}",
    "Training partner" to "Pareja de entrenamiento",
    "You see each other's plans and workouts live." to "Veis los planes y entrenamientos del otro en directo.",
    "Leave pair" to "Salir de la pareja",
    "New exercises" to "Ejercicios nuevos",
    "Sets × reps an exercise starts with when you add it to a plan or workout. Shared by both of you." to
        "Series × repeticiones con las que empieza un ejercicio al añadirlo a un plan o entrenamiento. Compartido entre los dos.",
    "Sets" to "Series",
    "Reps" to "Reps",
    "Rest timer" to "Temporizador de descanso",
    "Starts when you tick a set off; the phone buzzes when it's time for the next one." to
        "Empieza al marcar una serie; el móvil vibra cuando toca la siguiente.",
    "Appearance" to "Apariencia",
    "Just for this phone." to "Solo para este móvil.",
    "Phone setting" to "Ajuste del móvil",
    "Light" to "Claro",
    "Dark" to "Oscuro",
    "Language" to "Idioma",
    "Colours from your wallpaper" to "Colores del fondo de pantalla",
    "Instead of Gym's teal (you) and violet (partner)." to "En lugar del turquesa (tú) y el violeta (tu pareja) de Gym.",
    "Your gyms and their machine brands" to "Tus gimnasios y sus marcas de máquinas",
    "Export my data" to "Exportar mis datos",
    "A backup file of your plans, workouts, weights and progress, to save in Files or Drive" to
        "Una copia de tus planes, entrenamientos, pesos y progreso, para guardar en Archivos o Drive",
    "Sign out" to "Cerrar sesión",
    "Sign out?" to "¿Cerrar sesión?",
    "Workout data stored on this phone is cleared and the app restarts. Everything is still saved in your account." to
        "Se borran los datos guardados en este móvil y la app se reinicia. Todo sigue guardado en tu cuenta.",
    "Leave this pair?" to "¿Salir de esta pareja?",
    "You'll stop seeing your shared plans and workouts. The current pair code stops working; your partner gets a new one to invite you back." to
        "Dejarás de ver vuestros planes y entrenamientos compartidos. El código actual deja de funcionar; tu pareja recibe uno nuevo para volver a invitarte.",
    "Still connecting… The first start needs internet. After that the app works offline." to
        "Conectando… La primera vez necesita internet. Después la app funciona sin conexión.",

    // Sign-in and pairing
    "Plan and log workouts with your training partner. Both phones stay in sync live." to
        "Planifica y registra entrenamientos con tu pareja de entrenamiento. Los dos móviles se sincronizan en directo.",
    "Continue with Google" to "Continuar con Google",
    "Your plans and history are saved to your Google account, so they follow you to a new phone." to
        "Tus planes e historial se guardan en tu cuenta de Google, así que te siguen a un móvil nuevo.",
    "Pair up" to "Formad pareja",
    "You train as a pair: one of you starts it, the other joins with a code." to
        "Entrenáis en pareja: uno la crea y el otro se une con un código.",
    "Your first name" to "Tu nombre",
    "Has your partner already started? Enter their code" to "¿Tu pareja ya ha empezado? Introduce su código",
    "Pair code (6 letters)" to "Código de pareja (6 letras)",
    "It's on their Home screen and in Settings." to "Está en su pantalla de inicio y en Ajustes.",
    "Join my partner" to "Unirme a mi pareja",
    "  first of you to set up?  " to "  ¿eres el primero?  ",
    "Start a new pair" to "Crear una pareja nueva",
    "Start a new pair?" to "¿Crear una pareja nueva?",
    "Only one of you does this. You'll get a code for your partner to join with. If they've already started, go back and enter their code instead." to
        "Solo lo hace uno de los dos. Recibirás un código para que tu pareja se una. Si ya ha empezado, vuelve atrás e introduce su código.",
    "Use a different Google account" to "Usar otra cuenta de Google",
)
