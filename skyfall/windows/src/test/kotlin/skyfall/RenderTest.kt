package skyfall

import java.awt.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import org.junit.Test

class RenderTest {
    @Test
    fun smallIconUsesThePixelArtworkOnlyAt16px() {
        val tiny = skyfallLogo.getResolutionVariant(16.0, 16.0) as BufferedImage
        val source = ImageIO.read(checkNotNull(javaClass.getResource("/skyfall-16.png")))
        check(tiny.width == 16 && tiny.height == 16)
        for (y in 0 until 16) for (x in 0 until 16) check(tiny.getRGB(x, y) == source.getRGB(x, y))
        check(skyfallLogo.getResolutionVariant(17.0, 17.0).getWidth(null) == 20)
    }

    @Test
    fun drawOfflineAndApprovalStates() {
        SwingUtilities.invokeAndWait {
            val controls = Controls(Options())
            fun layoutTree(c: Container) {
                c.doLayout()
                c.components.filterIsInstance<Container>().forEach(::layoutTree)
            }
            fun draw(name: String) {
                controls.size = controls.preferredSize
                layoutTree(controls)
                val image =
                    BufferedImage(controls.width, controls.height, BufferedImage.TYPE_INT_ARGB)
                val g = image.createGraphics()
                controls.printAll(g)
                g.dispose()
                File("build/previews").mkdirs()
                ImageIO.write(image, "png", File("build/previews/$name.png"))
                check(controls.approve.isVisible == (name == "approval"))
            }
            draw("offline")
            controls.display(
                ViewState(
                    mode = Mode.ACT,
                    connected = true,
                    message = "This may be irreversible. Send the message to Alex?",
                    confirm = Step("tap", 838, 735, control = "Send"),
                )
            )
            draw("approval")
            controls.folded = true
            controls.display(ViewState())
            check(controls.preferredSize == Dimension(58, 58))
            draw("folded")
            val logo = skyfallLogo.resolutionVariants.last() as BufferedImage
            check(logo.width == 512 && logo.height == 512)
            check(logo.getRGB(0, 0) ushr 24 == 0)
            check(logo.getRGB(256, 256) ushr 24 == 255)
            check(skyfallLogo.getResolutionVariant(40.0, 40.0).getWidth(null) == 40)
            check(controls.handle.accessibleContext.accessibleName.contains("Skyfall"))
        }
    }

    @Test
    fun inkAndScaledCaptureUseSameScreenSpace() {
        val view = CanvasInk()
        view.setSize(1920, 1080)
        val image = BufferedImage(view.width, view.height, BufferedImage.TYPE_INT_RGB)
        val before = previewImage(image, "window")
        view.marks = demo
        val g = image.createGraphics()
        view.paint(g)
        g.dispose()
        val after = previewImage(image, "window")
        check(!after.matches(before))
        check(ImageIO.read(after.jpeg.inputStream()).width == 1440)
        check(image.getRGB(365, 410) != Color.BLACK.rgb)
    }
}
