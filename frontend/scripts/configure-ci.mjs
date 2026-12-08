import { readFile, writeFile } from 'node:fs/promises';

const propertyVariables = {
  artifactory_contextUrl: 'ARTIFACTORY_CONTEXT_URL',
  artifactory_projectRepoKey: 'ARTIFACTORY_PROJECT_REPO_KEY',
  artifactory_npm_repo: 'ARTIFACTORY_NPM_REPO',
  sonar_host_url: 'SONAR_HOST_URL',
};

const overrides = {};
for (const [property, variable] of Object.entries(propertyVariables)) {
  const value = process.env[variable]?.trim();
  if (value) overrides[property] = value;
}

if (Object.keys(overrides).length > 0) {
  const packagePath = new URL('../package.json', import.meta.url);
  const manifest = JSON.parse(await readFile(packagePath, 'utf8'));
  manifest.properties = { ...manifest.properties, ...overrides };
  await writeFile(packagePath, `${JSON.stringify(manifest, null, 2)}\n`);
}

async function configureYaml(file, key, value) {
  if (!value?.trim()) return;
  const path = new URL(`../${file}`, import.meta.url);
  const contents = await readFile(path, 'utf8');
  const line = `${key}: ${JSON.stringify(value.trim())}`;
  const existing = new RegExp(`^${key}:.*$`, 'm');
  const updated = existing.test(contents)
    ? contents.replace(existing, () => line)
    : `${contents.trimEnd()}\n${line}\n`;
  await writeFile(path, updated);
}

await configureYaml('build.yaml', 'snykScaOrgId', process.env.SNYK_SCA_ORG_ID);
await configureYaml('k8s.yaml', 'epm', process.env.EPM);
