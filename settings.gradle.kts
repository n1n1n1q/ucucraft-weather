rootProject.name = "ucucraft-weather"

// Region and climate-belt lookup comes from the sibling Natural Resources plugin (optional at runtime).
if (file("../ucucraft-natural-resources").isDirectory) includeBuild("../ucucraft-natural-resources")
