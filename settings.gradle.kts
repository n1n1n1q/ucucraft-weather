rootProject.name = "ucucraft-weather"

// Region and climate-belt lookup comes from the sibling Natural Resources plugin (optional at runtime).
if (file("../ucucraft-natural-resources").isDirectory) includeBuild("../ucucraft-natural-resources")

// Shared screen host. Countries provides the implementation and pack on the server.
if (file("../ucucraft-countries").isDirectory) includeBuild("../ucucraft-countries")

// Season and weather items (thermometer, fur coat, umbrella...) are identified through the Items API.
if (file("../ucucraft-items").isDirectory) includeBuild("../ucucraft-items")
