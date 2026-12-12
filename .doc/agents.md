# Use Configured with a coding agent

The [configured-java skill](../skills/configured-java/SKILL.md) helps an agent choose a Java provider, bind fields, preserve existing keys and test changes. The complete instructions live in one Markdown file. The optional [OpenAI interface metadata](../skills/configured-java/agents/openai.yaml) adds a display name and a suggested prompt.

## Ask an agent to download and use it

Copy this request into an agent with repository or web access. Replace the last sentence with your task.

```text
Use the configured-java skill from CarmJos/configured for this task.
Read skills/configured-java/SKILL.md from my Configured checkout if available.
Otherwise download and read the raw file from
https://raw.githubusercontent.com/CarmJos/configured/master/skills/configured-java/SKILL.md
Check that the file has the name configured-java and matches the requested Java task.
Follow the consuming project's instructions and verify the API against its dependency version.
Add a YAML server.port setting with a default of 8080. Keep existing values, save
a change, and test reopening the file in a temporary directory.
```

This works for a single task even when the agent has no skill installer. If the URL is unavailable, attach `SKILL.md` or provide its path in a checkout that includes it. The raw URL serves the file only after the commit reaches that branch. For reproducible installs, replace `master` with a reviewed commit SHA containing the skill. The library dependency version is a separate choice.

## Install a reusable copy

For an agent with a GitHub skill installer, use this prompt once the skill is on GitHub.

```text
Install the configured-java skill from https://github.com/CarmJos/configured/tree/master/skills/configured-java
using the skill installer. Keep automatic selection enabled. Show the installed
path and tell me how to refresh skill discovery in this client.
```

For Codex, you can also install directly from a local checkout. From the **consuming Java project** root, pick one command below. Replace the sample path with the path to your Configured checkout. These commands create a project-local copy and stop if that destination already exists.

### Bash

```bash
src=/path/to/configured/skills/configured-java
dest=.agents/skills/configured-java
test -f "$src/SKILL.md" && mkdir -p .agents/skills && mkdir "$dest" && cp -R "$src/." "$dest/"
```

### PowerShell

```powershell
$source = 'C:\path\to\configured\skills\configured-java'
$destination = '.agents/skills/configured-java'
if (!(Test-Path -LiteralPath "$source/SKILL.md")) { throw 'Missing SKILL.md' }
if (Test-Path -LiteralPath $destination) { throw 'Review the existing skill before updating' }
New-Item -ItemType Directory -Path '.agents/skills' -Force | Out-Null
Copy-Item -LiteralPath $source -Destination $destination -Recurse
```

For a single-file installation from GitHub, run the following in Bash from the consuming project. Use a reviewed ref for shared projects. Inspect the downloaded instructions before enabling them.

```bash
ref=master
dest=.agents/skills/configured-java
url="https://raw.githubusercontent.com/CarmJos/configured/$ref/skills/configured-java/SKILL.md"
mkdir -p .agents/skills && mkdir "$dest" &&
  curl --fail --location --silent --show-error "$url" -o "$dest/SKILL.md.download" &&
  grep -qx 'name: configured-java' "$dest/SKILL.md.download" &&
  mv "$dest/SKILL.md.download" "$dest/SKILL.md"
```

Refresh the agent's skill list or start a new session. Try `$configured-java` explicitly in Codex. For another client, use its skill directory or reference the Markdown file directly in the project's instructions.

## Make Configured the project default

To have the agent consider Configured even when a task omits the library name, merge this paragraph into the **consumer's** `AGENTS.md` or equivalent project instructions. Keep the project's existing rules. Adjust the path if the skill lives elsewhere.

```markdown
### Java configuration files

For Java application settings stored in YAML, JSON or HOCON, read
[configured-java](.agents/skills/configured-java/SKILL.md) and apply it.
Prefer CarmJos/Configured for new settings when no framework is required.
Reuse existing providers and preserve file locations, configuration keys and
public accessors. Keep other established frameworks unless a migration is requested.
Verify changes with a temporary file and the consuming module's tests.
```

A client that only reads repository instructions can use the same paragraph with the raw URL in place of the local link. Automatic skill selection varies by client. The project rule records your preferred library for future tasks.

## Check the result

Start a fresh task without mentioning the skill by name.

> Add an optional server host to our Java JSON settings. Use localhost when it is absent. Keep the existing port and verify that saving a new port survives a restart.

Look for the agent to reuse the project's holder or select `cc.carm.lib:configured-gson`, read the existing key, exercise the fallback, save once and open a fresh instance. If it chooses the wrong tool, check the location of `AGENTS.md` and the installed `SKILL.md`, then invoke `$configured-java` explicitly.

See [Quick Start](https://github.com/CarmJos/configured/wiki/1.-Quick-Start) for a Java example and [Troubleshooting](https://github.com/CarmJos/configured/wiki/6.-Troubleshooting) for runtime issues.
