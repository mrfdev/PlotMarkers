// Optional synthetic gameplay check. The browser has a fresh profile and can only load this fixture.
const assert = require("node:assert/strict")
const { chromium } = require("playwright")

async function check() {
    const url = process.argv[2]
    const offlineOwner = process.argv[3]
    if (offlineOwner) assert.ok(["MarkerTester", "MarkerGuest"].includes(offlineOwner))
    assert.match(url, /^http:\/\/127\.0\.0\.1:288(?:11|31)\/$/)
    const browser = await chromium.launch({
        channel: "chrome",
        headless: true,
        args: ["--disable-background-networking", "--disable-component-update", "--enable-unsafe-swiftshader",
               "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1"]
    })
    try {
        const page = await browser.newPage({viewport: {width: 1280, height: 900}, serviceWorkers: "block"})
        await page.route("**/*", route => route.request().url().startsWith(url) ? route.continue() : route.abort())
        const errors = []
        page.on("pageerror", error => errors.push(error.name))
        await page.goto(url + "#builders:52:63:52:260:0:0:0:0:perspective")
        await page.waitForFunction(() => {
            const sets = window.bluemap?.mapViewer?.markers?.markerSets
            return sets?.get("poimarkers")?.markers?.size === 1 && sets?.get("shapemarkers")?.markers?.size === 1
        })
        const icon = page.locator('img.bm-marker-poi-icon[src*="marker_tower_red.png"]').first()
        await icon.waitFor({state: "visible"})
        assert.ok(await icon.evaluate(image => image.naturalWidth > 0 && image.naturalHeight > 0))
        await page.screenshot({path: "icon.png"})
        await icon.click()
        const popup = page.locator(".bm-marker-highlight .bm-marker-poi-label").first()
        const lines = (await popup.innerText()).split(/\r?\n/)
        assert.equal(lines[0], offlineOwner || "MarkerTester")
        assert.equal(lines[1], "1;1")
        assert.equal(lines.length, 4)
        const format = offlineOwner ? /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/ : /^\d{2}\/\d{2}\/\d{2}$/
        for (const date of lines.slice(2)) assert.match(date, format)
        await page.screenshot({path: "popup.png", animations: "disabled"})
        assert.deepEqual(errors, [])
        console.log("PASS Chrome rendered both layers and opened the synthetic owner, ID and date popup")
    } finally {
        await browser.close()
    }
}

check().catch(error => {
    console.error(error)
    process.exitCode = 1
})
