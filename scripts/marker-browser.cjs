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
        await popup.waitFor({state: "visible"})
        const lines = (await popup.innerText()).split(/\r?\n/)
        assert.equal(lines[0], "Owner: " + (offlineOwner || "MarkerTester"))
        assert.equal(lines[1], "Plot: 1;1")
        // A newly joined player might not yet have a recorded last-seen timestamp.
        assert.ok(lines.length === 4 || (!offlineOwner && lines.length === 3))
        const format = offlineOwner ? /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/ : /^\d{2}\/\d{2}\/\d{2}$/
        for (const [index, row] of lines.slice(2).entries()) {
            const label = index ? "Last seen: " : "First played: "
            assert.ok(row.startsWith(label))
            assert.match(row.slice(label.length), format)
        }
        assert.ok(await popup.evaluate(element => {
            const bounds = element.getBoundingClientRect()
            const text = document.createRange()
            text.selectNodeContents(element)
            const content = text.getBoundingClientRect()
            return bounds.top >= 0 && bounds.left >= 0 && bounds.bottom <= innerHeight && bounds.right <= innerWidth
                && content.top >= bounds.top && content.left >= bounds.left
                && content.bottom <= bounds.bottom && content.right <= bounds.right
        }), "Popup must fit the viewport without clipping its text")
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
